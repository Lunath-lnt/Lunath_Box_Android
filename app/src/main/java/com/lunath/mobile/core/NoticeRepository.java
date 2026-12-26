package com.lunath.mobile.core;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Android-only notice repository. Fetches /config/android-notice.json (never the PC notice.json)
 * and caches exclusively to android_notice_cache.json via NoticeStore.
 */
public final class NoticeRepository {
    public static final String NOTICE_URL = "https://box.lunath.cn/config/android-notice.json";
    public static final String CACHE_FILE_NAME = NoticeStore.CACHE_FILE_NAME;
    public static final String BROWSER_UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36 LunathBoxMobile/1.0.0";

    public interface Callback {
        void onLoaded(List<NoticeParser.Notice> items, boolean fromCache);
        void onEmpty(boolean fromCache);
    }

    private NoticeRepository() {
    }

    private static String resolveBaseUrl(Context context) {
        SharedPreferences sp = context.getSharedPreferences("lunath_prefs", Context.MODE_PRIVATE);
        return sp.getString("update_base_url", NoticeStore.DEFAULT_BASE_URL);
    }

    public static void loadAsync(Context context, Callback cb) {
        final Context app = context.getApplicationContext();
        final String baseUrl = resolveBaseUrl(app);
        Handler main = new Handler(Looper.getMainLooper());
        Thread t = new Thread(() -> {
            NoticeStore.Outcome outcome = NoticeStore.load(app.getFilesDir(), baseUrl, NoticeRepository::fetchText);
            final List<NoticeParser.Notice> out = outcome.items;
            final boolean cached = outcome.fromCache;
            main.post(() -> {
                if (out != null && !out.isEmpty()) {
                    cb.onLoaded(out, cached);
                } else {
                    cb.onEmpty(cached);
                }
            });
        }, "notice-fetch-android");
        t.start();
    }

    public static String fetchAllNow(Context context) throws Exception {
        return fetchText(resolveNoticeUrl(context));
    }

    public static String resolveNoticeUrl(Context context) {
        return NoticeStore.resolveNoticeUrl(resolveBaseUrl(context));
    }

    public static File cacheFile(Context context) {
        return new File(context.getFilesDir(), CACHE_FILE_NAME);
    }

    private static String fetchText(String urlStr) throws IOException {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", BROWSER_UA);
            conn.setRequestProperty("Accept", "application/json");
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IOException("HTTP " + code);
            }
            try (InputStream in = conn.getInputStream()) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                long total = 0;
                while ((n = in.read(buf)) != -1) {
                    total += n;
                    if (total > 4 * 1024 * 1024L) {
                        throw new IOException("Notice payload too large");
                    }
                    bos.write(buf, 0, n);
                }
                return new String(bos.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }
}
