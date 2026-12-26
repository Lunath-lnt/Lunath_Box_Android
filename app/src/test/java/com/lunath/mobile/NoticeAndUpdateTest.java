package com.lunath.mobile;

import com.lunath.mobile.core.NoticeParser;
import com.lunath.mobile.core.UpdateChecker;
import org.junit.Test;
import static org.junit.Assert.*;

public class NoticeAndUpdateTest {
    @Test
    public void noticeParserSupportsBothAnnounceListAndItems() {
        String a = "{\"version\":1,\"announce_list\":[{\"title\":\"域名变更\",\"content\":\"新域名已启用\",\"important\":true,\"create_time\":\"2026-12-01\"},{\"title\":\"普通公告\",\"content\":\"正文\",\"important\":false,\"create_time\":\"2026-12-02\"}]}";
        NoticeParser.Result r1 = NoticeParser.parse(a);
        assertEquals(2, r1.items.size());
        assertTrue(r1.items.get(0).important);
        assertEquals("域名变更", r1.items.get(0).title);

        String b = "{\"version\":2,\"items\":[{\"title\":\"Site admin item\",\"content\":\"Body text\",\"important\":false,\"create_time\":\"2026-12-03\"}]}";
        NoticeParser.Result r2 = NoticeParser.parse(b);
        assertEquals(1, r2.items.size());
        assertEquals("Site admin item", r2.items.get(0).title);
        assertEquals(2, r2.version);
    }

    @Test
    public void updateFilterNeverPicksWindowsExeAndOnlyAcceptsAndroidApk() {
        String winOnly = "{\"version\":\"14.0.0\",\"assets\":[{\"name\":\"Lunath_Box_14.0.0.exe\",\"browser_download_url\":\"https://box.lunath.cn/Lunath_Box_14.0.0.exe\"}]}";
        assertNull(UpdateChecker.findAndroidRelease(winOnly));

        String mixed = "{\"tag_name\":\"v1.2.0\",\"name\":\"Android Release\",\"notes\":\"notes\",\"assets\":[" +
                "{\"name\":\"setup.exe\",\"browser_download_url\":\"https://box.lunath.cn/setup.exe\"}," +
                "{\"name\":\"LunathMobile.apk\",\"browser_download_url\":\"https://box.lunath.cn/LunathMobile.apk\",\"size\":123456,\"sha256\":\"" + "a".repeat(64) + "\"}]}";
        UpdateChecker.Release r = UpdateChecker.findAndroidRelease(mixed);
        assertNotNull(r);
        assertEquals("1.2.0", r.version);
        assertTrue(r.apkUrl.endsWith(".apk"));
        assertEquals(123456L, r.size);
        assertEquals(64, r.sha256.length());

        String flatAndroid = "[{\"platform\":\"android\",\"version\":\"2.0.1\",\"url\":\"https://box.lunath.cn/m.apk?token=1\",\"size\":999}]";
        UpdateChecker.Release r2 = UpdateChecker.findAndroidRelease(flatAndroid);
        assertNotNull(r2);
        assertEquals("2.0.1", r2.version);

        String fakeAndroidExe = "[{\"platform\":\"android\",\"version\":\"2.0.1\",\"url\":\"https://box.lunath.cn/setup.exe\"}]";
        assertNull(UpdateChecker.findAndroidRelease(fakeAndroidExe));

        assertTrue(UpdateChecker.compareVersions("1.10.0", "1.9.9") > 0);
        assertTrue(UpdateChecker.compareVersions("v1.0.0", "1.0.0") == 0);
        assertTrue(UpdateChecker.compareVersions("1.0.1", "1.0.0") > 0);
        assertTrue(UpdateChecker.compareVersions("1.0", "1.0.0") == 0);
    }
}
