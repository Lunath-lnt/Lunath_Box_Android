package com.lunath.mobile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lunath.mobile.core.NoticeParser;
import com.lunath.mobile.core.NoticeRepository;
import com.lunath.mobile.core.NoticeStore;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

public class NoticeIsolationTest {
    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    private static final String BACKEND_ANDROID_NOTICE_JSON =
            "{\"version\":1,\"update_time\":\"2026-12-25\",\"announce_list\":[" +
                    "{\"title\":\"安卓手机端 1.0.0 内测开启\",\"content\":\"这是仅面向安卓手机端的公告正文。\",\"important\":true,\"create_time\":\"2026-12-25 14:30:00\"}," +
                    "{\"title\":\"局域网互传使用说明\",\"content\":\"请确保手机与电脑处于同一局域网。\",\"important\":false,\"create_time\":\"2026-12-24 09:15:00\"}]}";

    private static final String PC_NOTICE_JSON =
            "{\"version\":3,\"update_time\":\"2026-12-20\",\"announce_list\":[" +
                    "{\"title\":\"PC_WINDOWS_ONLY_NOTICE\",\"content\":\"Windows PC only body must never appear on Android\",\"important\":true,\"create_time\":\"2026-12-20 10:00:00\"}]}";

    private File writePcCache() throws Exception {
        File f = new File(temp.getRoot(), NoticeStore.LEGACY_PC_CACHE_FILE_NAME);
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(PC_NOTICE_JSON.getBytes(StandardCharsets.UTF_8));
        }
        assertTrue(f.exists());
        return f;
    }

    @Test
    public void androidNoticeUrlDerivationAndCacheFileAreDedicated() {
        assertEquals("https://box.lunath.cn/config/android-notice.json", NoticeRepository.NOTICE_URL);
        assertFalse(NoticeRepository.NOTICE_URL.endsWith("/config/notice.json"));
        assertEquals(NoticeStore.CACHE_FILE_NAME, NoticeRepository.CACHE_FILE_NAME);
        assertEquals("android_notice_cache.json", NoticeStore.CACHE_FILE_NAME);
        assertNotEqualsString(NoticeStore.LEGACY_PC_CACHE_FILE_NAME, NoticeStore.CACHE_FILE_NAME);

        assertEquals("https://box.lunath.cn/config/android-notice.json",
                NoticeStore.resolveNoticeUrl("https://box.lunath.cn"));
        assertEquals("https://box.lunath.cn/config/android-notice.json",
                NoticeStore.resolveNoticeUrl("https://box.lunath.cn/"));
        assertEquals("http://192.168.1.88:8080/config/android-notice.json",
                NoticeStore.resolveNoticeUrl("http://192.168.1.88:8080/"));
        assertEquals("https://box.lunath.cn/config/android-notice.json", NoticeStore.resolveNoticeUrl(null));
        assertEquals("https://box.lunath.cn/config/android-notice.json", NoticeStore.resolveNoticeUrl("   "));
    }

    private static void assertNotEqualsString(String a, String b) {
        assertTrue(!a.equals(b));
    }

    @Test
    public void pcCacheNeverShownAndDeletedWhenFetchThrowsOffline() throws Exception {
        File pc = writePcCache();
        NoticeStore.Outcome outcome = NoticeStore.load(temp.getRoot(), "https://box.lunath.cn", url -> {
            assertEquals("https://box.lunath.cn/config/android-notice.json", url);
            throw new java.io.IOException("Simulated offline failure");
        });
        assertTrue(outcome.items.isEmpty());
        assertFalse(outcome.fromCache);
        assertFalse("Legacy PC notice_cache.json must be deleted", pc.exists());
        assertFalse("No Android cache should be fabricated on failure", NoticeStore.cacheFile(temp.getRoot()).exists());
    }

    @Test
    public void pcCacheNeverShownWhenServerReturns404HtmlNullOrInvalidJson() throws Exception {
        String[] invalidResponses = {"<html><body>404 Not Found</body></html>", null, "{\"version\":1}", "[]html", ""};
        for (String resp : invalidResponses) {
            File pc = writePcCache();
            NoticeStore.Outcome outcome = NoticeStore.load(temp.getRoot(), "https://box.lunath.cn", url -> resp);
            assertTrue("Must not fall back to PC cache for response: " + resp, outcome.items.isEmpty());
            assertFalse(outcome.fromCache);
            assertFalse(pc.exists());
        }
    }

    @Test
    public void fetchesRealBackendPayloadParsesFieldsAndCachesInAndroidFileOnly() throws Exception {
        writePcCache();
        final String[] requestedUrl = new String[1];
        NoticeStore.Outcome first = NoticeStore.load(temp.getRoot(), "https://box.lunath.cn/", url -> {
            requestedUrl[0] = url;
            return BACKEND_ANDROID_NOTICE_JSON;
        });
        assertEquals("https://box.lunath.cn/config/android-notice.json", requestedUrl[0]);
        assertFalse(first.fromCache);
        assertEquals(2, first.items.size());
        assertEquals("安卓手机端 1.0.0 内测开启", first.items.get(0).title);
        assertEquals("这是仅面向安卓手机端的公告正文。", first.items.get(0).content);
        assertTrue(first.items.get(0).important);
        assertEquals("2026-12-25 14:30:00", first.items.get(0).createTime);
        assertFalse(first.items.get(1).important);

        assertTrue(NoticeStore.cacheFile(temp.getRoot()).exists());
        assertFalse(new File(temp.getRoot(), NoticeStore.LEGACY_PC_CACHE_FILE_NAME).exists());

        // Second load offline falls back to android_notice_cache.json (not PC cache)
        NoticeStore.Outcome offline = NoticeStore.load(temp.getRoot(), "https://box.lunath.cn", url -> {
            throw new java.io.IOException("offline");
        });
        assertTrue(offline.fromCache);
        assertEquals(2, offline.items.size());
        assertEquals("安卓手机端 1.0.0 内测开启", offline.items.get(0).title);
    }

    @Test
    public void importantSupportsBackendBoolNumberOneAndStringTrueAndEmptyListIsAuthoritative() throws Exception {
        String mixed = "{\"version\":1,\"announce_list\":[" +
                "{\"title\":\"n1\",\"content\":\"c1\",\"important\":1,\"create_time\":\"2026-12-25 10:00:00\"}," +
                "{\"title\":\"n2\",\"content\":\"c2\",\"important\":\"true\",\"create_time\":\"2026-12-25 11:00:00\"}," +
                "{\"title\":\"n3\",\"content\":\"c3\",\"important\":\"false\",\"create_time\":\"2026-12-25 12:00:00\"}]}";
        NoticeStore.Outcome out = NoticeStore.load(temp.getRoot(), "https://box.lunath.cn", url -> mixed);
        assertEquals(3, out.items.size());
        assertTrue(out.items.get(0).important);
        assertTrue(out.items.get(1).important);
        assertFalse(out.items.get(2).important);

        // Backend publish empty announce_list [] is a valid payload and MUST overwrite stale cache, not fall back to it
        NoticeStore.Outcome emptyAuthoritative = NoticeStore.load(temp.getRoot(), "https://box.lunath.cn",
                url -> "{\"version\":1,\"update_time\":\"2026-12-25\",\"announce_list\":[]}");
        assertFalse(emptyAuthoritative.fromCache);
        assertTrue(emptyAuthoritative.items.isEmpty());

        NoticeStore.Outcome offlineAfterEmpty = NoticeStore.load(temp.getRoot(), "https://box.lunath.cn",
                url -> { throw new java.io.IOException("offline"); });
        assertTrue(offlineAfterEmpty.fromCache);
        assertTrue(offlineAfterEmpty.items.isEmpty());
    }

    @Test
    public void cacheIsBoundToOriginSoChangingUpdateBaseUrlNeverMixesCache() throws Exception {
        // Populate cache from production origin
        NoticeStore.load(temp.getRoot(), "https://box.lunath.cn", url -> BACKEND_ANDROID_NOTICE_JSON);

        // Switch update_base_url to LAN debug server (offline) -> must NOT show production cache
        NoticeStore.Outcome lanOffline = NoticeStore.load(temp.getRoot(), "http://192.168.1.50:8080",
                url -> { throw new java.io.IOException("offline"); });
        assertFalse(lanOffline.fromCache);
        assertTrue(lanOffline.items.isEmpty());

        // Switch back to original origin offline -> its own cache is available again
        NoticeStore.Outcome prodOffline = NoticeStore.load(temp.getRoot(), "https://box.lunath.cn",
                url -> { throw new java.io.IOException("offline"); });
        assertTrue(prodOffline.fromCache);
        assertEquals(2, prodOffline.items.size());

        // Untrusted cache file without origin meta must be rejected rather than shown blindly
        temp.newFolder("orphan");
        File dir2 = temp.newFolder("fresh-cache");
        try (FileOutputStream fo = new FileOutputStream(new File(dir2, NoticeStore.CACHE_FILE_NAME))) {
            fo.write(BACKEND_ANDROID_NOTICE_JSON.getBytes(StandardCharsets.UTF_8));
        }
        NoticeStore.Outcome noMeta = NoticeStore.load(dir2, "https://box.lunath.cn",
                url -> { throw new java.io.IOException("offline"); });
        assertFalse(noMeta.fromCache);
        assertTrue(noMeta.items.isEmpty());
    }

    @Test
    public void noticeParserKeepsAnnounceListAndItemsCompatibility() {
        NoticeParser.Result r = NoticeParser.parse("{\"version\":2,\"announce_list\":[{\"title\":\"A\",\"content\":\"B\",\"important\":true,\"create_time\":\"2026-12-25 08:00:00\"}]}");
        assertTrue(r.validPayload);
        assertEquals(2, r.version);
        List<NoticeParser.Notice> list = r.items;
        assertEquals(1, list.size());
        assertEquals("A", list.get(0).title);
        assertEquals("2026-12-25 08:00:00", list.get(0).createTime);

        NoticeParser.Result items = NoticeParser.parse("{\"items\":[{\"title\":\"I\",\"content\":\"C\",\"important\":false}]}");
        assertTrue(items.validPayload);
        assertEquals(1, items.items.size());
        assertEquals("I", items.items.get(0).title);
    }
}
