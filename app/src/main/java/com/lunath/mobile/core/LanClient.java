package com.lunath.mobile.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Client-side sender, ping and speed-test implementing lb-lan-transfer/1.
 */
public class LanClient {

    public interface ProgressListener {
        void onProgress(long sentBytes, long totalBytes, double mbPerSec, String status);
    }

    public static class SendResult {
        public boolean success;
        public boolean skipped;
        public long bytesSent;
        public long totalBytes;
        public long durationMs;
        public double speedMbps;
        public String targetName = "";
        public long resumedFromOffset = 0;
        public String error = "";

        public boolean skippedTarget;
    }

    private static class HttpResult {
        int status;
        String body;
        byte[] rawBytes;
        long elapsedMs;
    }

    private static HttpResult request(String method, String urlStr, byte[] body, String contentType, int timeoutMs) throws IOException {
        HttpURLConnection conn = null;
        long start = System.currentTimeMillis();
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setRequestMethod(method);
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(timeoutMs);
            conn.setUseCaches(false);
            conn.setRequestProperty("Connection", "close");
            conn.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36 LunathBoxMobile/1.0.0");
            if (body != null) {
                conn.setDoOutput(true);
                if (contentType != null) {
                    conn.setRequestProperty("Content-Type", contentType);
                }
                conn.setFixedLengthStreamingMode(body.length);
                try (OutputStream out = conn.getOutputStream()) {
                    out.write(body);
                    out.flush();
                }
            }
            int status = conn.getResponseCode();
            long elapsed = System.currentTimeMillis() - start;
            HttpResult r = new HttpResult();
            r.status = status;
            r.elapsedMs = elapsed;
            InputStream in = status >= 200 && status < 300 ? conn.getInputStream() : conn.getErrorStream();
            byte[] raw = new byte[0];
            if (in != null) {
                try (InputStream input = in) {
                    raw = LanProtocol.readAll(input, 70 * 1024 * 1024L);
                }
            }
            r.rawBytes = raw;
            r.body = new String(raw, StandardCharsets.UTF_8);
            return r;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    public static double ping(String host, int port, String code) throws IOException {
        String url = "http://" + host + ":" + port + "/api/lan-transfer/ping?code=" + LanProtocol.urlEncode(code);
        HttpResult r = request("GET", url, null, null, 8000);
        if (r.status != 200) {
            throw new IOException("HTTP " + r.status + " " + errorCode(r.body));
        }
        return r.elapsedMs;
    }

    public static double speedTestDownload(String host, int port, String code, long sizeBytes) throws IOException {
        String url = "http://" + host + ":" + port + "/api/lan-transfer/speed-test?code="
                + LanProtocol.urlEncode(code) + "&size=" + sizeBytes;
        HttpResult r = request("GET", url, null, null, 20000);
        if (r.status != 200) {
            throw new IOException("HTTP " + r.status + " " + errorCode(r.body));
        }
        long bytes = r.rawBytes.length;
        double secs = Math.max(0.001, r.elapsedMs / 1000.0);
        return (bytes / 1_000_000.0) / secs;
    }

    private static String errorCode(String body) {
        try {
            JsonObject o = JsonParser.parseString(body).getAsJsonObject();
            if (o.has("error")) {
                return o.get("error").getAsString();
            }
        } catch (Exception ignored) {
        }
        return "error";
    }

    public static class TargetExistsException extends Exception {
        public TargetExistsException(String msg) {
            super(msg);
        }
    }

    private static class PrepareOutcome {
        String session;
        int chunkSize;
        long nextOffset;
        String targetName;
        boolean skipped;
        boolean completed;
    }

    private static PrepareOutcome prepare(String host, int port, String code, String name, long size,
                                          String sha256, String onConflict) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("http://").append(host).append(':').append(port).append("/api/lan-transfer/prepare?")
                .append("name=").append(LanProtocol.urlEncode(name))
                .append("&size=").append(size)
                .append("&sha256=").append(LanProtocol.urlEncode(sha256))
                .append("&code=").append(LanProtocol.urlEncode(code))
                .append("&on_conflict=").append(LanProtocol.urlEncode(onConflict == null ? "rename" : onConflict));
        HttpResult r = request("GET", sb.toString(), null, null, 10000);
        if (r.status == 409 && "target_exists".equals(errorCode(r.body))) {
            return null;
        }
        if (r.status != 200) {
            throw new IOException("prepare HTTP " + r.status + " " + errorCode(r.body));
        }
        JsonObject o = JsonParser.parseString(r.body).getAsJsonObject();
        PrepareOutcome p = new PrepareOutcome();
        p.session = o.has("session") ? o.get("session").getAsString() : "";
        p.chunkSize = o.has("chunk_size") && o.get("chunk_size").getAsInt() > 0
                ? Math.min(o.get("chunk_size").getAsInt(), LanProtocol.MAX_CHUNK_SIZE) : LanProtocol.CHUNK_SIZE;
        p.nextOffset = o.has("next_offset") ? o.get("next_offset").getAsLong() : 0L;
        p.targetName = o.has("target_name") ? o.get("target_name").getAsString() : name;
        p.skipped = o.has("skipped") && o.get("skipped").getAsBoolean();
        p.completed = o.has("completed") && o.get("completed").getAsBoolean();
        return p;
    }

    public static SendResult sendFile(File source, String fileName, String host, int port, String code,
                                      String onConflict, ProgressListener listener)
            throws IOException, TargetExistsException, InterruptedException {
        if (source == null || !source.isFile()) {
            throw new IOException("Source file missing");
        }
        long size = source.length();
        String sha256 = LanProtocol.sha256File(source);
        byte[] key = LanProtocol.deriveKey(LanProtocol.normalizeCode(code), fileName, size, sha256);

        SendResult result = new SendResult();
        result.totalBytes = size;
        long overallStart = System.currentTimeMillis();

        String conflict = onConflict == null ? "rename" : onConflict;
        PrepareOutcome prep = prepare(host, port, code, fileName, size, sha256, conflict);
        if (prep == null) {
            throw new TargetExistsException("target_exists");
        }
        result.targetName = prep.targetName;
        if (prep.skipped) {
            result.success = true;
            result.skipped = true;
            result.skippedTarget = true;
            result.durationMs = Math.max(1L, System.currentTimeMillis() - overallStart);
            return result;
        }
        if (prep.completed) {
            result.success = true;
            result.bytesSent = 0;
            result.durationMs = Math.max(1L, System.currentTimeMillis() - overallStart);
            return result;
        }

        String session = prep.session;
        long offset = prep.nextOffset;
        result.resumedFromOffset = offset;
        long sessionStartOffset = offset;
        long lastProgressBytes = offset;
        long lastProgressTime = overallStart;
        int retries = 0;

        try (RandomAccessFile raf = new RandomAccessFile(source, "r")) {
            raf.seek(offset);
            while (offset < size) {
                int chunkSize = prep.chunkSize;
                int toRead = (int) Math.min(chunkSize, size - offset);
                byte[] plain = new byte[toRead];
                raf.seek(offset);
                raf.readFully(plain);
                byte[] cipher = plain.clone();
                LanProtocol.xorInPlace(cipher, key, offset);

                String chunkUrl = "http://" + host + ":" + port + "/api/lan-transfer/chunk/" + offset
                        + "?session=" + LanProtocol.urlEncode(session) + "&code=" + LanProtocol.urlEncode(code);
                try {
                    HttpResult cr = request("POST", chunkUrl, cipher, "application/octet-stream", 30000);
                    if (cr.status == 404 || cr.status == 409 || cr.status == 410
                            || cr.status >= 500 || cr.status == 429) {
                        throw new IOException("chunk HTTP " + cr.status + " " + errorCode(cr.body));
                    }
                    if (cr.status != 200) {
                        throw new IOException("chunk HTTP " + cr.status + " " + errorCode(cr.body));
                    }
                    JsonObject co = JsonParser.parseString(cr.body).getAsJsonObject();
                    long received = co.has("received") ? co.get("received").getAsLong() : (offset + toRead);
                    boolean completed = co.has("completed") && co.get("completed").getAsBoolean();
                    offset = Math.max(offset, received);
                    retries = 0;

                    long now = System.currentTimeMillis();
                    if (now - lastProgressTime >= 180 || offset >= size) {
                        double windowSec = Math.max(0.001, (now - lastProgressTime) / 1000.0);
                        double instSpeed = ((offset - lastProgressBytes) / 1_000_000.0) / windowSec;
                        if (listener != null) {
                            listener.onProgress(offset, size, instSpeed, "transferring");
                        }
                        lastProgressBytes = offset;
                        lastProgressTime = now;
                    }

                    if (completed) {
                        offset = size;
                        break;
                    }
                    if (offset >= size) {
                        // All bytes delivered: verify via prepare to confirm completed=true
                        PrepareOutcome confirm = prepare(host, port, code, fileName, size, sha256, "rename");
                        if (confirm != null && (confirm.completed || confirm.skipped)) {
                            break;
                        }
                        if (confirm != null && confirm.nextOffset < size) {
                            session = confirm.session;
                            offset = confirm.nextOffset;
                            result.resumedFromOffset = Math.min(result.resumedFromOffset, offset);
                            prep = confirm;
                        }
                    }
                } catch (IOException ex) {
                    retries++;
                    if (retries > 3) {
                        throw ex;
                    }
                    Thread.sleep(500L);
                    PrepareOutcome re = prepare(host, port, code, fileName, size, sha256, "rename");
                    if (re != null && re.skipped) {
                        result.success = true;
                        result.skipped = true;
                        result.durationMs = Math.max(1L, System.currentTimeMillis() - overallStart);
                        return result;
                    }
                    if (re != null && re.completed) {
                        offset = size;
                        break;
                    }
                    if (re == null) {
                        continue;
                    }
                    session = re.session;
                    prep = re;
                    offset = re.nextOffset;
                    if (offset > result.resumedFromOffset && result.resumedFromOffset == 0) {
                        // Keep original resume offset unless it was 0 and server already had partial data
                        result.resumedFromOffset = offset;
                    }
                    if (listener != null) {
                        listener.onProgress(offset, size, 0.0, "resuming");
                    }
                }
            }
        }

        result.bytesSent = size - sessionStartOffset;
        result.durationMs = Math.max(1L, System.currentTimeMillis() - overallStart);
        result.speedMbps = (result.bytesSent / 1_000_000.0) / (result.durationMs / 1000.0);
        result.success = offset >= size;
        if (!result.success) {
            result.error = "incomplete";
        }
        return result;
    }
}
