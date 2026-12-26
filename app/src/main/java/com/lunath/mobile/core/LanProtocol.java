package com.lunath.mobile.core;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

public final class LanProtocol {
    public static final String PROTOCOL = "lb-lan-transfer/1";
    public static final String MAGIC = "LBXFER01";
    public static final int CHUNK_SIZE = 1048576;
    public static final int LEGACY_CHUNK_SIZE = 262144;
    public static final int MAX_CHUNK_SIZE = 1048576;
    public static final long MAX_FILE_SIZE = 10L * 1024 * 1024 * 1024;
    public static final long SESSION_TTL_MS = 900_000L;
    public static final int DEFAULT_PORT = 52712;
    public static final int MAX_PORT = 52720;
    public static final int UDP_PORT = 52711;
    public static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private LanProtocol() {
    }

    public static byte[] deriveKey(String code, String name, long size, String sha256Hex) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(PROTOCOL.getBytes(StandardCharsets.UTF_8));
            md.update(code.getBytes(StandardCharsets.UTF_8));
            md.update(name.getBytes(StandardCharsets.UTF_8));
            for (int i = 0; i < 8; i++) {
                md.update((byte) ((size >>> (8 * i)) & 0xFFL));
            }
            md.update(sha256Hex.toLowerCase(Locale.US).getBytes(StandardCharsets.UTF_8));
            return md.digest();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public static void xorInPlace(byte[] data, byte[] key, long offset) {
        xorInPlace(data, 0, data.length, key, offset);
    }

    public static void xorInPlace(byte[] data, int off, int len, byte[] key, long offset) {
        for (int i = 0; i < len; i++) {
            int idx = (int) ((offset + (long) i) % key.length);
            if (idx < 0) {
                idx += key.length;
            }
            data[off + i] = (byte) (data[off + i] ^ key[idx]);
        }
    }

    public static String urlEncode(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8").replace("+", "%20");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static String urlDecode(String value) {
        try {
            return URLDecoder.decode(value, "UTF-8");
        } catch (Exception e) {
            return value;
        }
    }

    public static String partFileName(String targetName) {
        return targetName + ".part";
    }

    public static String normalizeCode(String code) {
        return code == null ? "" : code.trim().toUpperCase(Locale.US);
    }

    public static boolean isValidCode(String code) {
        String c = normalizeCode(code);
        if (c.length() < 8 || c.length() > 16) {
            return false;
        }
        for (int i = 0; i < c.length(); i++) {
            char ch = c.charAt(i);
            if (!((ch >= 'A' && ch <= 'Z') || (ch >= '0' && ch <= '9'))) {
                return false;
            }
        }
        return true;
    }

    public static boolean isWindowsReservedName(String stem) {
        String s = stem.toUpperCase(Locale.US);
        if (s.equals("CON") || s.equals("PRN") || s.equals("AUX") || s.equals("NUL")) {
            return true;
        }
        if (s.length() == 4 && (s.startsWith("COM") || s.startsWith("LPT"))) {
            char c = s.charAt(3);
            return c >= '1' && c <= '9';
        }
        return false;
    }

    /**
     * Mirrors PC Rust sanitize_file_name: strips directories, validates Windows unsafe characters,
     * trailing dot/space, reserved names and 240 UTF-8 byte limit.
     */
    public static String sanitizeFileName(String raw) {
        if (raw == null) {
            return null;
        }
        int slash = Math.max(raw.lastIndexOf('/'), raw.lastIndexOf('\\'));
        String name = (slash >= 0 ? raw.substring(slash + 1) : raw).trim();
        if (name.isEmpty() || name.equals(".") || name.equals("..")) {
            return null;
        }
        if (name.getBytes(StandardCharsets.UTF_8).length > 240) {
            return null;
        }
        if (name.endsWith(".") || name.endsWith(" ")) {
            return null;
        }
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name;
        if (isWindowsReservedName(stem)) {
            return null;
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                return null;
            }
            if (c == ':' || c == '*' || c == '?' || c == '"' || c == '<' || c == '>' || c == '|'
                    || c == '/' || c == '\\') {
                return null;
            }
        }
        return name;
    }

    public static String buildPairUri(String code, String host, int port, String deviceName) {
        return "lunathbox-lan://pair?v=1&code=" + urlEncode(normalizeCode(code))
                + "&host=" + urlEncode(host)
                + "&port=" + port
                + "&name=" + urlEncode(deviceName == null ? "" : deviceName);
    }

    public static boolean isLanAddress(InetAddress addr) {
        if (addr == null) {
            return false;
        }
        if (addr.isLoopbackAddress() || addr.isLinkLocalAddress() || addr.isSiteLocalAddress()) {
            return true;
        }
        byte[] b = addr.getAddress();
        if (b.length == 4) {
            int a = b[0] & 0xFF;
            int c = b[1] & 0xFF;
            return a == 100 && (c >= 64 && c <= 127);
        }
        if (b.length == 16) {
            int first = b[0] & 0xFF;
            return (first & 0xFE) == 0xFC;
        }
        return false;
    }

    public static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    public static byte[] hexToBytes(String hex) {
        String s = hex == null ? "" : hex.trim();
        int n = s.length();
        byte[] out = new byte[n / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    public static String sha256File(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            return sha256Stream(in);
        }
    }

    public static String sha256Stream(InputStream in) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) != -1) {
                if (n > 0) {
                    md.update(buf, 0, n);
                }
            }
            return toHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    public static String sha256Bytes(byte[] data) throws IOException {
        try {
            return toHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    public static byte[] readAll(InputStream in, long maxBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        long total = 0;
        int n;
        while ((n = in.read(buf)) != -1) {
            total += n;
            if (total > maxBytes) {
                throw new IOException("body too large");
            }
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }
}
