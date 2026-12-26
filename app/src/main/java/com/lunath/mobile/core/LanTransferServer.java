package com.lunath.mobile.core;

import com.google.gson.Gson;
import com.google.gson.JsonObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Pure-Java HTTP/1.1 server implementing lb-lan-transfer/1 identically to PC lan_transfer.rs.
 */
public class LanTransferServer {
    public static final long MAX_FILE_SIZE = LanProtocol.MAX_FILE_SIZE;
    private static final Gson GSON = new Gson();
    private static final SecureRandom RANDOM = new SecureRandom();

    public interface Callback {
        void onReceiveComplete(String name, long size, long durationMs, double speedMbps, boolean success, String error);
        void onServerStateChanged(boolean running, int port);
    }

    private static class Session {
        String id;
        long totalSize;
        String sha256;
        byte[] key;
        File tmpPath;
        File finalPath;
        long received;
        long lastActiveMs;
        long startedAtMs;
        long sessionBytes;
        boolean completed;
        String displayName;
        String peer;
    }

    private static class IpAuth {
        int failures;
        long lockedUntilMs;
    }

    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    private final Map<String, IpAuth> authByIp = new ConcurrentHashMap<>();
    private final String instanceId = randomHex(8);

    private volatile boolean running;
    private volatile int port = LanProtocol.DEFAULT_PORT;
    private volatile String code = "ABCD2345EF";
    private volatile File receiveDir;
    private volatile String deviceName = "Android";
    private ServerSocket serverSocket;
    private Thread acceptThread;
    private Thread udpThread;
    private Thread announceThread;
    private DatagramSocket udpSocket;
    private ExecutorService pool;
    private final Callback callback;

    public LanTransferServer(String initialCode, File defaultReceiveDir, String initialDeviceName, Callback callback) {
        this.code = LanProtocol.normalizeCode(initialCode);
        this.receiveDir = defaultReceiveDir;
        this.deviceName = initialDeviceName;
        this.callback = callback;
    }

    public boolean isRunning() {
        return running;
    }

    public int getPort() {
        return port;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String newCode) {
        this.code = LanProtocol.normalizeCode(newCode);
    }

    public File getReceiveDir() {
        return receiveDir;
    }

    public void setReceiveDir(File dir) {
        if (dir != null) {
            this.receiveDir = dir;
        }
    }

    public String getDeviceName() {
        return deviceName;
    }

    public void setDeviceName(String name) {
        if (name != null && !name.trim().isEmpty()) {
            this.deviceName = name.trim();
        }
    }

    public String getInstanceId() {
        return instanceId;
    }

    public synchronized boolean start() {
        if (running) {
            return true;
        }
        File dir = receiveDir;
        if (dir != null && !dir.exists()) {
            dir.mkdirs();
        }
        ServerSocket bound = null;
        for (int p = LanProtocol.DEFAULT_PORT; p <= LanProtocol.MAX_PORT; p++) {
            try {
                ServerSocket ss = new ServerSocket();
                ss.setReuseAddress(true);
                ss.bind(new InetSocketAddress("0.0.0.0", p), 64);
                bound = ss;
                port = p;
                break;
            } catch (IOException ignored) {
            }
        }
        if (bound == null) {
            notifyState(false, port);
            return false;
        }
        serverSocket = bound;
        running = true;
        pool = Executors.newFixedThreadPool(12, r -> {
            Thread t = new Thread(r, "lb-lan-worker");
            t.setDaemon(true);
            return t;
        });
        acceptThread = new Thread(this::acceptLoop, "lb-lan-accept");
        acceptThread.setDaemon(true);
        acceptThread.start();
        startUdpListener();
        startPeriodicAnnounce();
        notifyState(true, port);
        return true;
    }

    public synchronized void stop() {
        running = false;
        try {
            if (serverSocket != null) {
                serverSocket.close();
            }
        } catch (IOException ignored) {
        }
        try {
            if (udpSocket != null) {
                udpSocket.close();
            }
        } catch (Exception ignored) {
        }
        if (pool != null) {
            pool.shutdownNow();
            pool = null;
        }
        sessions.clear();
        notifyState(false, port);
    }

    private void notifyState(boolean isRunning, int p) {
        if (callback != null) {
            callback.onServerStateChanged(isRunning, p);
        }
    }

    private void acceptLoop() {
        while (running) {
            try {
                Socket socket = serverSocket.accept();
                socket.setTcpNoDelay(true);
                socket.setSoTimeout(30000);
                ExecutorService p = pool;
                if (p != null && !p.isShutdown()) {
                    p.execute(() -> handleSocket(socket));
                } else {
                    closeQuiet(socket);
                }
            } catch (IOException e) {
                if (!running) {
                    break;
                }
            }
        }
    }

    private static class HttpRequest {
        String method;
        String target;
        String path;
        Map<String, String> query = new HashMap<>();
        Map<String, String> headers = new HashMap<>();
        byte[] body;
        String remoteIp;
    }

    private void handleSocket(Socket socket) {
        try (Socket s = socket) {
            InputStream in = s.getInputStream();
            OutputStream out = s.getOutputStream();
            InetAddress remoteAddr = s.getInetAddress();
            String remoteIp = remoteAddr.getHostAddress();
            String headerLine = readLine(in, 16384);
            if (headerLine == null || headerLine.isEmpty()) {
                return;
            }
            String[] parts = headerLine.split(" ");
            if (parts.length < 3) {
                writeError(out, 400, "invalid_body", "bad request line");
                return;
            }
            HttpRequest req = new HttpRequest();
            req.method = parts[0].toUpperCase(Locale.US);
            req.target = parts[1];
            req.remoteIp = remoteIp;
            int qIdx = req.target.indexOf('?');
            req.path = qIdx >= 0 ? req.target.substring(0, qIdx) : req.target;
            String rawQuery = qIdx >= 0 ? req.target.substring(qIdx + 1) : "";
            req.query = parseQuery(rawQuery);

            String line;
            int totalHeaderBytes = headerLine.length();
            while ((line = readLine(in, 16384)) != null && !line.isEmpty()) {
                totalHeaderBytes += line.length();
                if (totalHeaderBytes > 32768) {
                    writeError(out, 400, "invalid_body", "headers too large");
                    return;
                }
                int colon = line.indexOf(':');
                if (colon > 0) {
                    req.headers.put(line.substring(0, colon).trim().toLowerCase(Locale.US),
                            line.substring(colon + 1).trim());
                }
            }
            if (req.method.equals("POST")) {
                int len = 0;
                String cl = req.headers.get("content-length");
                if (cl != null) {
                    try {
                        len = Integer.parseInt(cl.trim());
                    } catch (NumberFormatException ignored) {
                        writeError(out, 400, "invalid_body", "bad content-length");
                        return;
                    }
                }
                if (len < 0 || len > LanProtocol.MAX_CHUNK_SIZE + 1024) {
                    // Drain nothing, reject oversized immediately
                    writeError(out, 400, "invalid_chunk_size", "chunk too large");
                    return;
                }
                req.body = readExact(in, len);
                if (req.body == null) {
                    writeError(out, 400, "invalid_body", "unexpected end of body");
                    return;
                }
            }

            if (!LanProtocol.isLanAddress(remoteAddr)) {
                writeError(out, 403, "lan_only", "only LAN clients are allowed");
                return;
            }
            if (req.method.equals("OPTIONS")) {
                writeResponse(out, 200, "application/json", "{}".getBytes(StandardCharsets.UTF_8));
                return;
            }
            route(req, out);
        } catch (Exception e) {
            try {
                writeError(socket.getOutputStream(), 500, "write_failed", String.valueOf(e.getMessage()));
            } catch (Exception ignored) {
            }
        }
    }

    private void route(HttpRequest req, OutputStream out) throws IOException {
        String codeParam = req.query.get("code");
        if (!checkAuth(req.remoteIp, codeParam, out)) {
            return;
        }
        if (req.method.equals("GET") && req.path.equals("/api/lan-transfer/ping")) {
            JsonObject o = new JsonObject();
            o.addProperty("ok", true);
            o.addProperty("protocol", LanProtocol.PROTOCOL);
            o.addProperty("port", port);
            o.addProperty("server_time_ms", System.currentTimeMillis());
            writeJson(out, 200, o.toString());
            return;
        }
        if (req.method.equals("GET") && req.path.equals("/api/lan-transfer/speed-test")) {
            long size = 4 * 1024 * 1024;
            try {
                size = Long.parseLong(req.query.getOrDefault("size", "4194304"));
            } catch (NumberFormatException ignored) {
            }
            size = Math.max(1024, Math.min(64L * 1024 * 1024, size));
            byte[] data = new byte[(int) size];
            for (int i = 0; i < data.length; i++) {
                data[i] = (byte) (i % 251);
            }
            writeResponse(out, 200, "application/octet-stream", data);
            return;
        }
        if (req.method.equals("GET") && req.path.equals("/api/lan-transfer/prepare")) {
            handlePrepare(req, out);
            return;
        }
        if (req.method.equals("POST") && req.path.startsWith("/api/lan-transfer/chunk/")) {
            String offsetStr = req.path.substring("/api/lan-transfer/chunk/".length());
            handleChunk(req, offsetStr, out);
            return;
        }
        writeError(out, 404, "unknown_session", "endpoint not found");
    }

    private boolean checkAuth(String remoteIp, String codeParam, OutputStream out) throws IOException {
        long now = System.currentTimeMillis();
        IpAuth auth = authByIp.computeIfAbsent(remoteIp, k -> new IpAuth());
        synchronized (auth) {
            if (auth.lockedUntilMs > now) {
                writeError(out, 429, "code_locked", "too many failed attempts, locked");
                return false;
            }
            String given = LanProtocol.normalizeCode(codeParam);
            if (!given.equals(code)) {
                auth.failures++;
                if (auth.failures >= 5) {
                    auth.lockedUntilMs = now + 5 * 60 * 1000L;
                    auth.failures = 0;
                }
                writeError(out, 401, "invalid_code", "invalid pairing code");
                return false;
            }
            auth.failures = 0;
            return true;
        }
    }

    private void handlePrepare(HttpRequest req, OutputStream out) throws IOException {
        clearExpiredSessions();
        String name = req.query.get("name");
        long size;
        String sha256 = req.query.get("sha256");
        try {
            size = Long.parseLong(req.query.get("size"));
        } catch (Exception e) {
            writeError(out, 400, "invalid_metadata", "invalid size");
            return;
        }
        if (name == null || size < 0 || size > MAX_FILE_SIZE || sha256 == null
                || sha256.length() != 64 || !sha256.matches("(?i)[0-9a-f]{64}")) {
            writeError(out, 400, "invalid_metadata", "invalid file metadata");
            return;
        }
        sha256 = sha256.toLowerCase(Locale.US);
        String onConflict = req.query.getOrDefault("on_conflict", "rename");
        File root = receiveDir;
        if (!root.exists() && !root.mkdirs()) {
            writeError(out, 500, "create_failed", "cannot create receive folder");
            return;
        }

        String safeBase = LanProtocol.sanitizeFileName(name);
        if (safeBase == null) {
            writeError(out, 400, "unsafe_name", "unsafe file name");
            return;
        }
        File baseFile = new File(root, safeBase);
        if (!baseFile.getCanonicalFile().getParentFile().equals(root.getCanonicalFile())) {
            writeError(out, 400, "unsafe_name", "unsafe path");
            return;
        }

        File finalFile = null;
        if (baseFile.exists()) {
            if ("skip".equals(onConflict)) {
                JsonObject o = new JsonObject();
                o.addProperty("session", "");
                o.addProperty("chunk_size", LanProtocol.CHUNK_SIZE);
                o.addProperty("next_offset", size);
                o.addProperty("target_name", safeBase);
                o.addProperty("skipped", true);
                o.addProperty("completed", false);
                writeJson(out, 200, o.toString());
                return;
            }
            if ("error".equals(onConflict)) {
                writeError(out, 409, "target_exists", "target file already exists");
                return;
            }
            finalFile = pickRenamedFile(root, safeBase);
            if (finalFile == null) {
                writeError(out, 409, "too_many_conflicts", "too many conflicts");
                return;
            }
        } else {
            finalFile = baseFile;
        }

        String targetName = finalFile.getName();
        File partFile = new File(root, LanProtocol.partFileName(targetName));
        long existingLen = partFile.exists() ? partFile.length() : 0L;
        long nextOffset = Math.min(existingLen, size);
        try (RandomAccessFile raf = new RandomAccessFile(partFile, "rw")) {
            if (raf.length() != nextOffset) {
                raf.setLength(nextOffset);
            }
        }

        String sessionId = randomHex(16);
        byte[] key = LanProtocol.deriveKey(code, name, size, sha256);

        if (nextOffset == size) {
            String digest = LanProtocol.sha256File(partFile);
            if (digest.equals(sha256)) {
                File actualFinal = finalizePart(partFile, finalFile);
                JsonObject o = new JsonObject();
                o.addProperty("session", sessionId);
                o.addProperty("chunk_size", LanProtocol.CHUNK_SIZE);
                o.addProperty("next_offset", size);
                o.addProperty("target_name", actualFinal.getName());
                o.addProperty("skipped", false);
                o.addProperty("completed", true);
                writeJson(out, 200, o.toString());
                notifyReceive(name, size, 0L, 0.0, true, null);
                return;
            } else if (size > 0) {
                partFile.delete();
                try (RandomAccessFile raf = new RandomAccessFile(partFile, "rw")) {
                    raf.setLength(0);
                } catch (IOException e) {
                    writeError(out, 500, "create_failed", "cannot reset part file");
                    return;
                }
                nextOffset = 0;
            } else {
                writeError(out, 400, "sha256_mismatch", "sha256 mismatch");
                return;
            }
        }

        Session s = new Session();
        s.id = sessionId;
        s.totalSize = size;
        s.sha256 = sha256;
        s.key = key;
        s.tmpPath = partFile;
        s.finalPath = finalFile;
        s.received = nextOffset;
        s.lastActiveMs = System.currentTimeMillis();
        s.startedAtMs = s.lastActiveMs;
        s.displayName = name;
        s.peer = req.remoteIp;
        sessions.put(sessionId, s);

        JsonObject o = new JsonObject();
        o.addProperty("session", sessionId);
        o.addProperty("chunk_size", LanProtocol.CHUNK_SIZE);
        o.addProperty("next_offset", nextOffset);
        o.addProperty("target_name", targetName);
        o.addProperty("skipped", false);
        o.addProperty("completed", false);
        writeJson(out, 200, o.toString());
    }

    private void handleChunk(HttpRequest req, String offsetStr, OutputStream out) throws IOException {
        long offset;
        try {
            if (!offsetStr.matches("[0-9]+")) {
                throw new NumberFormatException();
            }
            offset = Long.parseLong(offsetStr);
        } catch (NumberFormatException e) {
            writeError(out, 400, "invalid_offset", "invalid offset");
            return;
        }
        String contentType = req.headers.getOrDefault("content-type", "");
        int semi = contentType.indexOf(';');
        String ct = (semi >= 0 ? contentType.substring(0, semi) : contentType).trim();
        if (!ct.equals("application/octet-stream")) {
            writeError(out, 415, "unsupported_media_type", "expected application/octet-stream");
            return;
        }
        byte[] body = req.body == null ? new byte[0] : req.body;
        if (body.length == 0 || body.length > LanProtocol.MAX_CHUNK_SIZE) {
            writeError(out, 400, "invalid_chunk_size", "invalid chunk size");
            return;
        }
        String sessionId = req.query.getOrDefault("session", "");
        Session s = sessions.get(sessionId);
        if (s == null) {
            writeError(out, 404, "unknown_session", "unknown session");
            return;
        }

        synchronized (s) {
            if (s.completed) {
                writeChunkJson(out, s.totalSize, true);
                return;
            }
            long now = System.currentTimeMillis();
            if (now - s.lastActiveMs >= LanProtocol.SESSION_TTL_MS) {
                sessions.remove(s.id);
                writeError(out, 410, "session_expired", "session expired");
                return;
            }
            if (offset != s.received || offset + body.length > s.totalSize) {
                writeError(out, 409, "unexpected_offset", "expected offset " + s.received);
                return;
            }
            byte[] plain = body.clone();
            LanProtocol.xorInPlace(plain, s.key, offset);
            try (RandomAccessFile raf = new RandomAccessFile(s.tmpPath, "rw")) {
                raf.seek(offset);
                raf.write(plain);
            } catch (IOException e) {
                writeError(out, 500, "write_failed", "cannot write chunk");
                return;
            }
            s.received += plain.length;
            s.sessionBytes += plain.length;
            s.lastActiveMs = now;

            if (s.received == s.totalSize) {
                String digest = LanProtocol.sha256File(s.tmpPath);
                long elapsed = Math.max(1L, System.currentTimeMillis() - s.startedAtMs);
                if (!digest.equals(s.sha256)) {
                    s.tmpPath.delete();
                    sessions.remove(s.id);
                    writeError(out, 400, "sha256_mismatch", "sha256 mismatch");
                    notifyReceive(s.displayName, s.totalSize, elapsed, 0.0, false, "sha256_mismatch");
                    return;
                }
                finalizePart(s.tmpPath, s.finalPath);
                s.completed = true;
                double speed = (s.sessionBytes / 1_000_000.0) / (elapsed / 1000.0);
                notifyReceive(s.displayName, s.totalSize, elapsed, speed, true, null);
            }
            writeChunkJson(out, s.received, s.completed);
        }
    }

    private static File finalizePart(File part, File desired) throws IOException {
        File target = desired;
        if (target.exists()) {
            target = pickRenamedFile(target.getParentFile(), desired.getName());
        }
        if (part.renameTo(target)) {
            return target;
        }
        if (QuarantineEngine.moveWithFallback(part, target, part.length())) {
            return target;
        }
        throw new IOException("rename failed");
    }

    private static File pickRenamedFile(File root, String safeName) {
        int dot = safeName.lastIndexOf('.');
        String stem = dot > 0 ? safeName.substring(0, dot) : safeName;
        String ext = dot > 0 ? safeName.substring(dot) : "";
        for (int i = 1; i <= 10000; i++) {
            File cand = new File(root, stem + " (" + i + ")" + ext);
            if (!cand.exists() && !new File(root, LanProtocol.partFileName(cand.getName())).exists()) {
                return cand;
            }
        }
        return null;
    }

    private void clearExpiredSessions() {
        long now = System.currentTimeMillis();
        for (Session s : sessions.values()) {
            if (!s.completed && now - s.lastActiveMs >= LanProtocol.SESSION_TTL_MS) {
                sessions.remove(s.id);
            }
        }
    }

    private void notifyReceive(String name, long size, long durationMs, double speedMbps, boolean success, String error) {
        if (callback != null) {
            callback.onReceiveComplete(name, size, durationMs, speedMbps, success, error);
        }
    }

    // ---- UDP Discovery (lb-lan-transfer/1 spec section 7) ----

    private void startUdpListener() {
        Thread t = new Thread(() -> {
            DatagramSocket sock = null;
            try {
                try {
                    DatagramSocket ds = new DatagramSocket(null);
                    ds.setReuseAddress(true);
                    ds.bind(new InetSocketAddress("0.0.0.0", LanProtocol.UDP_PORT));
                    sock = ds;
                } catch (IOException bindFail) {
                    sock = new DatagramSocket(new InetSocketAddress("0.0.0.0", 0));
                }
                sock.setBroadcast(true);
                udpSocket = sock;
                byte[] buf = new byte[8192];
                while (running && !sock.isClosed()) {
                    DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                    try {
                        sock.receive(pkt);
                    } catch (SocketTimeoutException ignored) {
                        continue;
                    } catch (IOException e) {
                        if (!running || sock.isClosed()) {
                            break;
                        }
                        continue;
                    }
                    handleUdpPacket(sock, pkt);
                }
            } catch (Exception ignored) {
            } finally {
                if (sock != null) {
                    sock.close();
                }
            }
        }, "lb-lan-udp");
        t.setDaemon(true);
        udpThread = t;
        t.start();
    }

    private void handleUdpPacket(DatagramSocket sock, DatagramPacket pkt) {
        try {
            byte[] data = pkt.getData();
            int len = pkt.getLength();
            if (len == 8 && new String(data, 0, 8, StandardCharsets.US_ASCII).equals(LanProtocol.MAGIC)) {
                byte[] bin = buildLegacyBinaryAnnounce();
                sock.send(new DatagramPacket(bin, bin.length, pkt.getAddress(), pkt.getPort()));
                return;
            }
            String text = new String(data, pkt.getOffset(), len, StandardCharsets.UTF_8);
            JsonObject o = com.google.gson.JsonParser.parseString(text).getAsJsonObject();
            if (!o.has("magic") || !LanProtocol.MAGIC.equals(o.get("magic").getAsString())) {
                return;
            }
            if (!o.has("type") || !"probe".equals(o.get("type").getAsString())) {
                return;
            }
            String pCode = o.has("code") ? LanProtocol.normalizeCode(o.get("code").getAsString()) : "";
            if (!pCode.equals(code)) {
                return;
            }
            byte[] reply = buildAnnounceJson().getBytes(StandardCharsets.UTF_8);
            sock.send(new DatagramPacket(reply, reply.length, pkt.getAddress(), pkt.getPort()));
        } catch (Exception ignored) {
        }
    }

    private String buildAnnounceJson() {
        JsonObject o = new JsonObject();
        o.addProperty("magic", LanProtocol.MAGIC);
        o.addProperty("type", "announce");
        o.addProperty("protocol", LanProtocol.PROTOCOL);
        o.addProperty("code", code);
        o.addProperty("name", deviceName);
        o.addProperty("ip", detectLanIp());
        o.addProperty("port", port);
        o.addProperty("instance_id", instanceId);
        return o.toString();
    }

    private byte[] buildLegacyBinaryAnnounce() throws IOException {
        byte[] magic = LanProtocol.MAGIC.getBytes(StandardCharsets.US_ASCII);
        byte[] proto = LanProtocol.PROTOCOL.getBytes(StandardCharsets.UTF_8);
        byte[] c = code.getBytes(StandardCharsets.US_ASCII);
        byte[] ip = detectLanIp().getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(magic);
        out.write(proto.length & 0xFF);
        out.write(proto);
        out.write(c.length & 0xFF);
        out.write(c);
        out.write(ip.length & 0xFF);
        out.write(ip);
        return out.toByteArray();
    }

    private void startPeriodicAnnounce() {
        Thread t = new Thread(() -> {
            while (running) {
                try {
                    byte[] payload = buildAnnounceJson().getBytes(StandardCharsets.UTF_8);
                    try (DatagramSocket s = new DatagramSocket()) {
                        s.setBroadcast(true);
                        s.send(new DatagramPacket(payload, payload.length,
                                InetAddress.getByName("255.255.255.255"), LanProtocol.UDP_PORT));
                    }
                    Thread.sleep(10000L);
                } catch (Exception e) {
                    if (!running) {
                        break;
                    }
                }
            }
        }, "lb-lan-announce");
        t.setDaemon(true);
        announceThread = t;
        t.start();
    }

    public static class PeerDevice {
        public String name;
        public String ip;
        public int port;
        public String code;

        public String addressText() {
            return ip + ":" + port;
        }
    }

    public List<PeerDevice> discoverPeers(long timeoutMs) {
        List<PeerDevice> found = new ArrayList<>();
        Map<String, Boolean> seen = new HashMap<>();
        DatagramSocket sock = null;
        try {
            sock = new DatagramSocket(new InetSocketAddress("0.0.0.0", 0));
            sock.setBroadcast(true);
            sock.setSoTimeout(200);
            JsonObject probe = new JsonObject();
            probe.addProperty("magic", LanProtocol.MAGIC);
            probe.addProperty("type", "probe");
            probe.addProperty("protocol", LanProtocol.PROTOCOL);
            probe.addProperty("code", code);
            probe.addProperty("name", deviceName);
            byte[] payload = probe.toString().getBytes(StandardCharsets.UTF_8);
            sock.send(new DatagramPacket(payload, payload.length,
                    InetAddress.getByName("255.255.255.255"), LanProtocol.UDP_PORT));

            long deadline = System.currentTimeMillis() + timeoutMs;
            byte[] buf = new byte[8192];
            while (System.currentTimeMillis() < deadline) {
                DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                try {
                    sock.receive(pkt);
                    String text = new String(pkt.getData(), pkt.getOffset(), pkt.getLength(), StandardCharsets.UTF_8);
                    JsonObject o = com.google.gson.JsonParser.parseString(text).getAsJsonObject();
                    if (!o.has("magic") || !LanProtocol.MAGIC.equals(o.get("magic").getAsString())) {
                        continue;
                    }
                    if (!o.has("type") || !"announce".equals(o.get("type").getAsString())) {
                        continue;
                    }
                    String pCode = o.has("code") ? LanProtocol.normalizeCode(o.get("code").getAsString()) : "";
                    if (!pCode.equals(code)) {
                        continue;
                    }
                    String inst = o.has("instance_id") ? o.get("instance_id").getAsString() : "";
                    if (instanceId.equals(inst)) {
                        continue;
                    }
                    String srcIp = pkt.getAddress().getHostAddress();
                    int pPort = o.has("port") ? o.get("port").getAsInt() : port;
                    String key = srcIp + ":" + pPort;
                    if (!seen.containsKey(key)) {
                        seen.put(key, true);
                        PeerDevice d = new PeerDevice();
                        d.name = o.has("name") ? o.get("name").getAsString() : srcIp;
                        d.ip = srcIp;
                        d.port = pPort;
                        d.code = pCode;
                        found.add(d);
                    }
                } catch (SocketTimeoutException ignored) {
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (sock != null) {
                sock.close();
            }
        }
        return found;
    }

    public static String detectLanIp() {
        try {
            java.util.Enumeration<java.net.NetworkInterface> ifaces = java.net.NetworkInterface.getNetworkInterfaces();
            List<String> candidates = new ArrayList<>();
            while (ifaces != null && ifaces.hasMoreElements()) {
                java.net.NetworkInterface ni = ifaces.nextElement();
                try {
                    if (!ni.isUp() || ni.isLoopback() || ni.isVirtual()) {
                        continue;
                    }
                } catch (Exception ignored) {
                }
                java.util.Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (a instanceof java.net.Inet4Address && !a.isLoopbackAddress()) {
                        String host = a.getHostAddress();
                        if (host != null && !host.startsWith("169.254.")) {
                            candidates.add(host);
                        }
                    }
                }
            }
            for (String c : candidates) {
                if (!c.startsWith("10.0.2.")) {
                    return c;
                }
            }
            if (!candidates.isEmpty()) {
                return candidates.get(0);
            }
        } catch (Exception ignored) {
        }
        return "127.0.0.1";
    }

    private static byte[] readExact(InputStream in, int len) throws IOException {
        byte[] out = new byte[len];
        int off = 0;
        while (off < len) {
            int n = in.read(out, off, len - off);
            if (n < 0) {
                return null;
            }
            off += n;
        }
        return out;
    }

    private static String readLine(InputStream in, int maxLen) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') {
                byte[] arr = buf.toByteArray();
                int len = arr.length;
                if (len > 0 && arr[len - 1] == '\r') {
                    len--;
                }
                return new String(arr, 0, len, StandardCharsets.UTF_8);
            }
            if (b != '\r') {
                buf.write(b);
            }
            if (buf.size() > maxLen) {
                throw new IOException("line too long");
            }
        }
        return buf.size() == 0 ? null : buf.toString("UTF-8");
    }

    private static Map<String, String> parseQuery(String raw) {
        Map<String, String> map = new HashMap<>();
        if (raw == null || raw.isEmpty()) {
            return map;
        }
        String[] pairs = raw.split("&");
        for (String pair : pairs) {
            int eq = pair.indexOf('=');
            if (eq >= 0) {
                map.put(LanProtocol.urlDecode(pair.substring(0, eq)),
                        LanProtocol.urlDecode(pair.substring(eq + 1)));
            } else if (!pair.isEmpty()) {
                map.put(LanProtocol.urlDecode(pair), "");
            }
        }
        return map;
    }

    private static void writeJson(OutputStream out, int status, String json) throws IOException {
        writeResponse(out, status, "application/json; charset=utf-8", json.getBytes(StandardCharsets.UTF_8));
    }

    private static void writeChunkJson(OutputStream out, long received, boolean completed) throws IOException {
        JsonObject o = new JsonObject();
        o.addProperty("received", received);
        o.addProperty("completed", completed);
        writeJson(out, 200, o.toString());
    }

    private static void writeError(OutputStream out, int status, String error, String message) throws IOException {
        JsonObject o = new JsonObject();
        o.addProperty("error", error);
        o.addProperty("message", message == null ? "" : message);
        writeJson(out, status, o.toString());
    }

    private static void writeResponse(OutputStream out, int status, String contentType, byte[] body) throws IOException {
        String reason = reasonPhrase(status);
        StringBuilder sb = new StringBuilder();
        sb.append("HTTP/1.1 ").append(status).append(' ').append(reason).append("\r\n");
        sb.append("Content-Type: ").append(contentType).append("\r\n");
        sb.append("Content-Length: ").append(body.length).append("\r\n");
        sb.append("Access-Control-Allow-Origin: *\r\n");
        sb.append("Access-Control-Allow-Headers: *\r\n");
        sb.append("Access-Control-Allow-Methods: GET,POST,OPTIONS\r\n");
        sb.append("Connection: close\r\n");
        sb.append("\r\n");
        out.write(sb.toString().getBytes(StandardCharsets.ISO_8859_1));
        if (body.length > 0) {
            out.write(body);
        }
        out.flush();
    }

    private static String reasonPhrase(int code) {
        switch (code) {
            case 200: return "OK";
            case 400: return "Bad Request";
            case 401: return "Unauthorized";
            case 403: return "Forbidden";
            case 404: return "Not Found";
            case 409: return "Conflict";
            case 410: return "Gone";
            case 415: return "Unsupported Media Type";
            case 429: return "Too Many Requests";
            case 500: return "Internal Server Error";
            default: return "Status";
        }
    }

    private static String randomHex(int byteCount) {
        byte[] b = new byte[byteCount];
        RANDOM.nextBytes(b);
        return LanProtocol.toHex(b);
    }

    private static void closeQuiet(Socket s) {
        try {
            s.close();
        } catch (IOException ignored) {
        }
    }
}
