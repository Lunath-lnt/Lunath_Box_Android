package com.lunath.mobile.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class UpdateChecker {
    public static class Release {
        public String version = "";
        public long versionCode = 0L;
        public String title = "";
        public String notes = "";
        public String apkUrl = "";
        public long size = -1L;
        public String sha256 = "";
        public String signingSha256 = "";
        public String platform = "";
        public String channel = "stable";
        public String status = "active";
        public int rollout = 100;
        public boolean forceUpdate = false;
        public boolean isRollback = false;
        public String rollbackTarget = "";
        public long rollbackFromVersionCode = 0L;
    }

    public static final class Evaluation {
        public final Release release;
        public final UpdatePolicy.Decision decision;

        public Evaluation(Release release, UpdatePolicy.Decision decision) {
            this.release = release;
            this.decision = decision;
        }

        public boolean hasPrompt() {
            return release != null && decision != null && decision.prompt;
        }
    }

    public static final class Verification {
        public final boolean ok;
        public final String reason;

        Verification(boolean ok, String reason) {
            this.ok = ok;
            this.reason = reason;
        }
    }

    private UpdateChecker() {
    }

    /**
     * Official public feed URL without device_id query.
     * Server only pre-filters rollout when device_id/did query is present; omitting it lets client
     * perform rollout bucketing exactly once with RolloutPolicy (no double-filter shrink).
     */
    public static String publicFeedUrl(String baseUrl) {
        return normalizeBase(baseUrl) + "/config/android-releases.json";
    }

    public static List<String> endpoints(String baseUrl) {
        List<String> urls = new ArrayList<>();
        urls.add(publicFeedUrl(baseUrl));
        urls.add(normalizeBase(baseUrl) + "/api/releases?platform=android");
        return urls;
    }

    private static String normalizeBase(String baseUrl) {
        String b = baseUrl == null ? "" : baseUrl.trim();
        if (b.isEmpty()) {
            b = "https://box.lunath.cn";
        }
        while (b.endsWith("/")) {
            b = b.substring(0, b.length() - 1);
        }
        return b;
    }

    public static String fetchText(String urlStr, int timeoutMs) throws IOException {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36 LunathBoxMobile/1.0.0");
            conn.setRequestProperty("Accept", "application/json");
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IOException("HTTP " + code);
            }
            try (InputStream in = conn.getInputStream()) {
                return new String(readStream(in, 4 * 1024 * 1024L), StandardCharsets.UTF_8);
            }
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    /**
     * Strict update evaluation over a feed JSON: filters status=active, valid http(s) .apk URL (non-loopback),
     * 64-hex sha256 and size, rollout bucket once, and normal/rollback version rules. Picks highest priority candidate.
     */
    public static Evaluation evaluateFeed(String json, long currentVersionCode, String currentVersionName, String deviceId) {
        List<Release> list = parseReleases(json);
        Release best = null;
        UpdatePolicy.Decision bestDecision = null;
        for (Release r : list) {
            UpdatePolicy.Decision d = UpdatePolicy.evaluate(currentVersionCode, currentVersionName, r, deviceId);
            if (d.prompt) {
                if (best == null || isBetterCandidate(r, best)) {
                    best = r;
                    bestDecision = d;
                }
            }
        }
        if (best == null) {
            return new Evaluation(null, UpdatePolicy.Decision.none("no_prompt_candidate"));
        }
        return new Evaluation(best, bestDecision);
    }

    private static boolean isBetterCandidate(Release a, Release b) {
        if (a.versionCode != b.versionCode) {
            return a.versionCode > b.versionCode;
        }
        if (a.isRollback != b.isRollback) {
            return a.isRollback;
        }
        return compareVersions(a.version, b.version) > 0;
    }

    public static List<Release> parseReleases(String json) {
        List<Release> out = new ArrayList<>();
        if (json == null || json.trim().isEmpty()) {
            return out;
        }
        try {
            List<JsonObject> objects = new ArrayList<>();
            collectReleaseObjects(JsonParser.parseString(json), objects);
            for (JsonObject obj : objects) {
                Release r = extractRelease(obj);
                if (r != null) {
                    out.add(r);
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    /**
     * Lenient legacy extractor kept for compatibility: returns best syntactically Android .apk item
     * without requiring versionCode/size, while never selecting Windows .exe or non-APK URLs.
     */
    public static Release findAndroidRelease(String json) {
        List<Release> list = parseReleases(json);
        Release best = null;
        for (Release r : list) {
            if (best == null || compareVersions(r.version, best.version) > 0
                    || (compareVersions(r.version, best.version) == 0 && r.versionCode > best.versionCode)) {
                best = r;
            }
        }
        return best;
    }

    private static void collectReleaseObjects(JsonElement el, List<JsonObject> out) {
        if (el == null || el.isJsonNull()) {
            return;
        }
        if (el.isJsonArray()) {
            for (JsonElement child : el.getAsJsonArray()) {
                if (child.isJsonObject()) {
                    out.add(child.getAsJsonObject());
                }
            }
            return;
        }
        if (el.isJsonObject()) {
            JsonObject obj = el.getAsJsonObject();
            String[] arrayKeys = {"releases", "items", "results", "list"};
            boolean foundArray = false;
            for (String k : arrayKeys) {
                if (obj.has(k) && obj.get(k).isJsonArray()) {
                    foundArray = true;
                    for (JsonElement child : obj.getAsJsonArray(k)) {
                        if (child.isJsonObject()) {
                            out.add(child.getAsJsonObject());
                        }
                    }
                }
            }
            if (obj.has("data") && (obj.get("data").isJsonArray() || obj.get("data").isJsonObject())) {
                collectReleaseObjects(obj.get("data"), out);
            }
            if (!foundArray && containsAny(obj, "version", "versionCode", "tag_name", "tag", "assets", "url", "apk_url")) {
                out.add(obj);
            }
        }
    }

    private static boolean containsAny(JsonObject obj, String... keys) {
        for (String k : keys) {
            if (obj.has(k)) {
                return true;
            }
        }
        return false;
    }

    private static Release extractRelease(JsonObject obj) {
        String platform = str(obj, "platform").toLowerCase(Locale.US);
        Release r = new Release();
        r.platform = platform;
        r.version = cleanVersion(firstNonEmpty(str(obj, "version"), str(obj, "tag_name"), str(obj, "tag")));
        r.title = firstNonEmpty(str(obj, "title"), str(obj, "name"), r.version);
        r.notes = firstNonEmpty(str(obj, "notes"), str(obj, "body"), str(obj, "changelog"), str(obj, "description"));
        r.sha256 = str(obj, "sha256").replace(" ", "").trim().toLowerCase(Locale.US);
        if (r.sha256.isEmpty()) {
            r.sha256 = str(obj, "file_sha256").replace(" ", "").trim().toLowerCase(Locale.US);
        }
        r.signingSha256 = str(obj, "signingSha256").replace(":", "").replace(" ", "").trim().toLowerCase(Locale.US);
        r.versionCode = firstLong(obj, "versionCode", "version_code");
        r.status = obj.has("status") ? str(obj, "status").trim() : "active";
        r.channel = firstNonEmpty(str(obj, "channel"), "stable").trim().toLowerCase(Locale.US);
        r.rollout = obj.has("rollout") ? (int) firstLong(obj, "rollout") : 100;
        r.forceUpdate = boolField(obj, "forceUpdate") || boolField(obj, "force_update");
        r.isRollback = boolField(obj, "isRollback");
        r.rollbackTarget = str(obj, "rollbackTarget");
        r.rollbackFromVersionCode = firstLong(obj, "rollbackFromVersionCode");

        boolean explicitNonAndroid = !platform.isEmpty() && !platform.equals("android") && !platform.equals("apk");

        // 1) Direct item with own download URL (backend public feed has platform=android and url)
        if (!explicitNonAndroid) {
            String directUrl = firstNonEmpty(str(obj, "url"), str(obj, "apk_url"), str(obj, "apkUrl"), str(obj, "download_url"), str(obj, "href"));
            if (isApkUrl(directUrl)) {
                r.apkUrl = directUrl.trim();
                r.size = firstLong(obj, "size", "file_size", "size_bytes");
                return r;
            }
        }

        // 2) Nested assets: strictly android platform or .apk filename (never .exe)
        if (obj.has("assets") && obj.get("assets").isJsonArray()) {
            JsonArray assets = obj.getAsJsonArray("assets");
            for (JsonElement a : assets) {
                if (!a.isJsonObject()) {
                    continue;
                }
                JsonObject asset = a.getAsJsonObject();
                String ap = str(asset, "platform").toLowerCase(Locale.US);
                String url = firstNonEmpty(str(asset, "browser_download_url"), str(asset, "download_url"), str(asset, "url"));
                String name = firstNonEmpty(str(asset, "name"), str(asset, "file_name"), url);
                if (url.toLowerCase(Locale.US).contains(".exe")) {
                    continue;
                }
                boolean matches = ap.equals("android") || isApkUrl(name) || isApkUrl(url);
                if (matches && isApkUrl(url)) {
                    r.apkUrl = url.trim();
                    r.size = firstLong(asset, "size", "file_size", "size_bytes");
                    if (r.sha256.isEmpty()) {
                        r.sha256 = firstNonEmpty(str(asset, "sha256"), str(asset, "digest")).toLowerCase(Locale.US);
                    }
                    if (!r.title.isEmpty() && r.title.equals(r.version)) {
                        r.title = name;
                    }
                    return r;
                }
            }
        }

        return null;
    }

    /**
     * Strict APK URL validation: http(s) scheme only, no credentials, no localhost/127.x/0.0.0.0/::1 loopback host,
     * decoded path (not query!) must end with .apk.
     */
    public static boolean isApkUrl(String url) {
        if (url == null) {
            return false;
        }
        String u = url.trim();
        if (u.isEmpty()) {
            return false;
        }
        for (int i = 0; i < u.length(); i++) {
            if (u.charAt(i) <= 32) {
                return false;
            }
        }
        try {
            URI uri = new URI(u);
            String scheme = uri.getScheme();
            if (scheme == null || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))) {
                return false;
            }
            if (uri.getUserInfo() != null) {
                return false;
            }
            String host = uri.getHost();
            if (host == null || host.trim().isEmpty()) {
                return false;
            }
            String h = host.toLowerCase(Locale.US);
            if (h.startsWith("[") && h.endsWith("]")) {
                h = h.substring(1, h.length() - 1);
            }
            if (h.equals("localhost") || h.endsWith(".localhost") || h.equals("0.0.0.0")
                    || h.equals("::1") || h.equals("0:0:0:0:0:0:0:1") || h.startsWith("127.") || h.startsWith("::ffff:127.")) {
                return false;
            }
            String path = uri.getPath();
            if (path == null || !path.toLowerCase(Locale.US).endsWith(".apk")) {
                return false;
            }
            return !path.contains("..");
        } catch (Exception e) {
            return false;
        }
    }

    private static long firstLong(JsonObject obj, String... keys) {
        for (String k : keys) {
            if (obj.has(k) && obj.get(k).isJsonPrimitive()) {
                try {
                    return obj.get(k).getAsLong();
                } catch (Exception ignored) {
                }
            }
        }
        return 0L;
    }

    private static boolean boolField(JsonObject obj, String key) {
        if (!obj.has(key) || !obj.get(key).isJsonPrimitive()) {
            return false;
        }
        try {
            String s = obj.get(key).getAsString().trim().toLowerCase(Locale.US);
            return "true".equals(s) || "1".equals(s);
        } catch (Exception e) {
            return false;
        }
    }

    private static String str(JsonObject o, String k) {
        if (o.has(k) && o.get(k).isJsonPrimitive()) {
            try {
                String v = o.get(k).getAsString();
                return v == null ? "" : v;
            } catch (Exception ignored) {
            }
        }
        return "";
    }

    private static String firstNonEmpty(String... values) {
        for (String s : values) {
            if (s != null && !s.isEmpty()) {
                return s;
            }
        }
        return "";
    }

    public static String cleanVersion(String v) {
        String s = v == null ? "" : v.trim();
        if (s.startsWith("v") || s.startsWith("V")) {
            s = s.substring(1);
        }
        return s;
    }

    public static int compareVersions(String a, String b) {
        String[] pa = cleanVersion(a).split("\\.");
        String[] pb = cleanVersion(b).split("\\.");
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            long va = i < pa.length ? parseLeadingDigits(pa[i]) : 0L;
            long vb = i < pb.length ? parseLeadingDigits(pb[i]) : 0L;
            if (va != vb) {
                return Long.compare(va, vb);
            }
        }
        return 0;
    }

    private static long parseLeadingDigits(String s) {
        long val = 0;
        boolean any = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                break;
            }
            any = true;
            val = val * 10 + (c - '0');
            if (val > 1_000_000_000L) {
                return 1_000_000_000L;
            }
        }
        return any ? val : 0L;
    }

    public static void validateDownloadSpec(Release release) throws IOException {
        if (release == null || !isApkUrl(release.apkUrl)) {
            throw new IOException("Invalid or non-APK download URL");
        }
        if (release.sha256 == null || !release.sha256.matches("(?i)[0-9a-f]{64}")) {
            throw new IOException("Missing or invalid SHA-256 digest for APK verification");
        }
        if (release.size <= 0L) {
            throw new IOException("Missing or invalid APK size");
        }
    }

    /**
     * Pure JVM-testable verification of a downloaded APK file. On any size or SHA-256 mismatch
     * (or invalid expectation), deletes the bad file and returns ok=false.
     */
    public static Verification verifyDownloadedFile(File file, long expectedSize, String expectedSha256) {
        if (file == null || !file.exists() || !file.isFile()) {
            return new Verification(false, "missing_file");
        }
        if (expectedSize <= 0L || expectedSha256 == null || !expectedSha256.matches("(?i)[0-9a-f]{64}")) {
            file.delete();
            return new Verification(false, "invalid_expectation");
        }
        try {
            if (file.length() != expectedSize) {
                file.delete();
                return new Verification(false, "size_mismatch");
            }
            String digest;
            try (FileInputStream fin = new FileInputStream(file)) {
                digest = sha256HexStream(fin);
            }
            if (!digest.equalsIgnoreCase(expectedSha256.trim())) {
                file.delete();
                return new Verification(false, "sha256_mismatch");
            }
            return new Verification(true, "ok");
        } catch (Exception e) {
            file.delete();
            return new Verification(false, "io_error");
        }
    }

    public static File downloadVerified(Release release, File targetFile, long timeoutMs,
                                        DownloadListener listener) throws IOException {
        validateDownloadSpec(release);
        File parent = targetFile.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Cannot create download dir");
        }
        File part = new File(targetFile.getAbsolutePath() + ".part");
        HttpURLConnection conn = null;
        try {
            if (part.exists()) {
                part.delete();
            }
            conn = (HttpURLConnection) new URL(release.apkUrl).openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout((int) Math.min(timeoutMs, 15000));
            conn.setReadTimeout((int) timeoutMs);
            conn.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36 LunathBoxMobile/1.0.0");
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IOException("HTTP " + code);
            }
            long expectedSize = release.size;
            long written = 0;
            try (InputStream in = conn.getInputStream();
                 OutputStream out = new FileOutputStream(part)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                    written += n;
                    if (written > expectedSize) {
                        throw new IOException("Downloaded bytes exceed expected size");
                    }
                    if (listener != null) {
                        listener.onProgress(written, expectedSize);
                    }
                }
                out.flush();
            }
            Verification v = verifyDownloadedFile(part, release.size, release.sha256);
            if (!v.ok) {
                throw new IOException("APK verification failed: " + v.reason);
            }
            if (targetFile.exists() && !targetFile.delete()) {
                part.delete();
                throw new IOException("Cannot replace old apk");
            }
            if (!part.renameTo(targetFile)) {
                part.delete();
                throw new IOException("Cannot finalize apk");
            }
            return targetFile;
        } catch (Exception e) {
            if (part.exists()) {
                part.delete();
            }
            if (e instanceof IOException) {
                throw (IOException) e;
            }
            throw new IOException(e);
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static String sha256HexStream(InputStream in) throws Exception {
        java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) != -1) {
            md.update(buf, 0, n);
        }
        byte[] digest = md.digest();
        StringBuilder sb = new StringBuilder(64);
        for (byte b : digest) {
            sb.append(String.format(Locale.US, "%02x", b & 0xff));
        }
        return sb.toString();
    }

    private static byte[] readStream(InputStream in, long maxBytes) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        long total = 0;
        int n;
        while ((n = in.read(buf)) != -1) {
            total += n;
            if (total > maxBytes) {
                throw new IOException("Stream exceeds limit");
            }
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    public interface DownloadListener {
        void onProgress(long doneBytes, long totalBytes);
    }
}
