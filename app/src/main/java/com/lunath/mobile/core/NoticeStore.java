package com.lunath.mobile.core;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Pure Java storage and fallback policy for Android notices.
 * Uses only filesDir files and never reads or falls back to the PC notice_cache.json.
 */
public final class NoticeStore {
    public static final String DEFAULT_BASE_URL = "https://box.lunath.cn";
    public static final String NOTICE_PATH = "/config/android-notice.json";
    public static final String CACHE_FILE_NAME = "android_notice_cache.json";
    public static final String LEGACY_PC_CACHE_FILE_NAME = "notice_cache.json";
    public static final String ORIGIN_META_FILE = "android_notice_cache_origin.txt";

    public interface Fetcher {
        String fetch(String url) throws Exception;
    }

    public static final class Outcome {
        public final List<NoticeParser.Notice> items;
        public final boolean fromCache;
        public final String url;

        Outcome(List<NoticeParser.Notice> items, boolean fromCache, String url) {
            this.items = items;
            this.fromCache = fromCache;
            this.url = url;
        }
    }

    private NoticeStore() {
    }

    public static String normalizeBase(String baseUrl) {
        String b = baseUrl == null || baseUrl.trim().isEmpty() ? DEFAULT_BASE_URL : baseUrl.trim();
        while (b.endsWith("/")) {
            b = b.substring(0, b.length() - 1);
        }
        return b;
    }

    public static String resolveNoticeUrl(String baseUrl) {
        return normalizeBase(baseUrl) + NOTICE_PATH;
    }

    public static File cacheFile(File filesDir) {
        return new File(filesDir, CACHE_FILE_NAME);
    }

    /**
     * Fetches Android notice JSON via injected fetcher; on failure reads only Android cache for the same origin.
     * Always deletes legacy PC notice_cache.json first and never reads from it.
     */
    public static Outcome load(File filesDir, String baseUrl, Fetcher fetcher) {
        if (filesDir == null) {
            return new Outcome(new ArrayList<>(), false, resolveNoticeUrl(baseUrl));
        }
        filesDir.mkdirs();
        File legacy = new File(filesDir, LEGACY_PC_CACHE_FILE_NAME);
        if (legacy.exists()) {
            legacy.delete();
        }
        String origin = normalizeBase(baseUrl);
        String url = resolveNoticeUrl(baseUrl);

        String raw = null;
        try {
            raw = fetcher.fetch(url);
        } catch (Exception ignored) {
        }
        if (raw != null && !raw.trim().isEmpty()) {
            try {
                NoticeParser.Result parsed = NoticeParser.parse(raw);
                if (parsed.validPayload) {
                    writeCache(filesDir, raw, origin);
                    return new Outcome(parsed.items, false, url);
                }
            } catch (Exception ignored) {
            }
        }

        String cached = readAndroidCacheIfSameOrigin(filesDir, origin);
        if (cached != null) {
            try {
                NoticeParser.Result parsed = NoticeParser.parse(cached);
                if (parsed.validPayload) {
                    return new Outcome(parsed.items, true, url);
                }
            } catch (Exception ignored) {
            }
        }
        return new Outcome(new ArrayList<>(), false, url);
    }

    private static void writeCache(File filesDir, String raw, String origin) {
        try {
            File target = cacheFile(filesDir);
            File tmp = new File(filesDir, CACHE_FILE_NAME + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(raw.getBytes(StandardCharsets.UTF_8));
                out.flush();
            }
            if (target.exists()) {
                target.delete();
            }
            tmp.renameTo(target);
            File meta = new File(filesDir, ORIGIN_META_FILE);
            try (FileOutputStream out = new FileOutputStream(meta)) {
                out.write(origin.getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {
        }
    }

    private static String readAndroidCacheIfSameOrigin(File filesDir, String origin) {
        File meta = new File(filesDir, ORIGIN_META_FILE);
        File cache = cacheFile(filesDir);
        if (!cache.exists() || !meta.exists()) {
            return null;
        }
        try {
            String metaOrigin;
            try (FileInputStream min = new FileInputStream(meta)) {
                metaOrigin = new String(readStream(min, 64 * 1024L), StandardCharsets.UTF_8).trim();
            }
            if (!origin.equals(metaOrigin)) {
                return null;
            }
            try (FileInputStream in = new FileInputStream(cache)) {
                return new String(readStream(in, 4 * 1024 * 1024L), StandardCharsets.UTF_8);
            }
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] readStream(java.io.InputStream in, long maxBytes) throws java.io.IOException {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        long total = 0;
        int n;
        while ((n = in.read(buf)) != -1) {
            total += n;
            if (total > maxBytes) {
                throw new java.io.IOException("Stream exceeds limit");
            }
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }
}
