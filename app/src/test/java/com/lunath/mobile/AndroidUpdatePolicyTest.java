package com.lunath.mobile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.lunath.mobile.core.RolloutPolicy;
import com.lunath.mobile.core.UpdateChecker;
import com.lunath.mobile.core.UpdatePolicy;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public class AndroidUpdatePolicyTest {
    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    private static final String GOOD_SHA = sha256("lunath-apk-content");
    private static final String APK_URL = "https://box.lunath.cn/releases/LunathBox-2.0.0.apk";

    private static String sha256(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format(java.util.Locale.US, "%02x", b & 0xff));
            return sb.toString();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static JsonObject baseItem(String version, long vc, String status, int rollout, boolean force) {
        JsonObject o = new JsonObject();
        o.addProperty("version", version);
        o.addProperty("title", "Lunath Box " + version);
        o.addProperty("versionCode", vc);
        o.addProperty("platform", "android");
        o.addProperty("channel", "stable");
        o.addProperty("status", status);
        o.addProperty("url", "https://box.lunath.cn/releases/LunathBox-" + version + ".apk");
        o.addProperty("apkUrl", "https://box.lunath.cn/releases/LunathBox-" + version + ".apk");
        o.addProperty("apk_url", "https://box.lunath.cn/releases/LunathBox-" + version + ".apk");
        o.addProperty("sha256", GOOD_SHA);
        o.addProperty("size", 8_500_000L);
        o.addProperty("notes", "1. 新增安卓独立公告\n2. 性能自适应档位");
        o.addProperty("forceUpdate", force);
        o.addProperty("rollout", rollout);
        o.addProperty("signingSha256", GOOD_SHA);
        o.addProperty("isRollback", false);
        o.addProperty("rollbackTarget", "");
        o.addProperty("rollbackFromVersionCode", 0);
        o.addProperty("published_at", "2026-12-25 12:00:00");
        return o;
    }

    private static String feed(JsonObject... items) {
        JsonObject root = new JsonObject();
        root.addProperty("version", 1);
        root.addProperty("update_time", "2026-12-25");
        JsonArray arr = new JsonArray();
        for (JsonObject it : items) arr.add(it);
        root.add("releases", arr);
        return root.toString();
    }

    @Test
    public void publicFeedUrlAndEndpointsUsePublicJsonWithoutDeviceIdOrAdminApi() {
        assertEquals("https://box.lunath.cn/config/android-releases.json",
                UpdateChecker.publicFeedUrl("https://box.lunath.cn"));
        assertEquals("https://box.lunath.cn/config/android-releases.json",
                UpdateChecker.publicFeedUrl("https://box.lunath.cn/"));
        List<String> ep = UpdateChecker.endpoints("https://box.lunath.cn");
        assertEquals("https://box.lunath.cn/config/android-releases.json", ep.get(0));
        for (String u : ep) {
            assertFalse("Client must not pass device_id so server does not pre-filter rollout", u.contains("device_id"));
            assertFalse(u.contains("did="));
            assertFalse("Admin API must never be called by the phone", u.contains("/api/config/android-releases"));
        }
        assertFalse(UpdateChecker.publicFeedUrl("https://box.lunath.cn").contains("?"));
    }

    @Test
    public void statusActiveOnlyPausedNeverPromptsEvenForceUpdateAndRolledBackRawNotPrompted() {
        JsonObject active = baseItem("2.0.0", 200, "active", 100, false);
        UpdateChecker.Evaluation ev = UpdateChecker.evaluateFeed(feed(active), 1L, "1.0.0", "device-42");
        assertTrue(ev.hasPrompt());
        assertEquals(200L, ev.release.versionCode);
        assertTrue(ev.decision.prompt);

        JsonObject paused = baseItem("9.9.9", 999, "paused", 100, true);
        UpdatePolicy.Decision pd = UpdatePolicy.evaluate(1L, "1.0.0",
                UpdateChecker.parseReleases(feed(paused)).get(0), "device-42");
        assertFalse(pd.prompt);
        assertFalse(pd.forceUpdate);
        assertEquals("status_not_active", pd.reason);
        assertFalse(UpdateChecker.evaluateFeed(feed(paused), 1L, "1.0.0", "device-42").hasPrompt());

        JsonObject rawRolledBack = baseItem("8.0.0", 800, "rolled_back", 100, true);
        assertFalse(UpdateChecker.evaluateFeed(feed(rawRolledBack), 1L, "1.0.0", "device-42").hasPrompt());

        // Case-insensitive active and legacy feed with absent status key
        UpdateChecker.Evaluation legacy = UpdateChecker.evaluateFeed(
                "[{\"platform\":\"android\",\"version\":\"1.1.0\",\"versionCode\":110,\"url\":\"" + APK_URL
                        + "\",\"sha256\":\"" + GOOD_SHA + "\",\"size\":8500000}]", 1L, "1.0.0", "dev-x");
        assertTrue(legacy.hasPrompt());
    }

    @Test
    public void forceUpdateAndNotesAreFaithfullyParsedAndForceDialogNonCancelable() {
        JsonObject forceObj = baseItem("2.0.0", 200, "active", 100, true);
        String detailedNotes = "【强制更新】\n- 修复局域网断线重连\n- 安全清理隔离区优化\n- 性能自适应档位上线";
        forceObj.addProperty("notes", detailedNotes);
        forceObj.addProperty("body", detailedNotes);

        UpdateChecker.Evaluation ev = UpdateChecker.evaluateFeed(feed(forceObj), 1L, "1.0.0", "dev-1");
        assertTrue(ev.hasPrompt());
        assertTrue(ev.decision.forceUpdate);
        assertTrue(ev.release.forceUpdate);
        assertFalse("Force update dialog must NOT be cancelable", ev.decision.cancelableDialog);
        assertEquals(detailedNotes, ev.release.notes);

        // string "true" also treated as forceUpdate true
        forceObj.addProperty("forceUpdate", "true");
        assertTrue(UpdatePolicy.evaluate(1L, "1.0.0",
                UpdateChecker.parseReleases(feed(forceObj)).get(0), "d").forceUpdate);

        // body fallback when notes absent
        JsonObject bodyOnly = baseItem("2.1.0", 210, "active", 100, false);
        bodyOnly.remove("notes");
        bodyOnly.addProperty("body", "body changelog text");
        UpdateChecker.Release r = UpdateChecker.parseReleases(feed(bodyOnly)).get(0);
        assertEquals("body changelog text", r.notes);
        assertTrue(UpdatePolicy.evaluate(1L, "1.0.0", r, "d").cancelableDialog);
    }

    @Test
    public void rolloutHashMatchesBackendExactVectorsAndBucketCounts() {
        assertEquals(18, RolloutPolicy.bucket("dev-001", 2L, "stable"));
        assertEquals(63, RolloutPolicy.bucket("device-42", 200L, "stable"));
        assertEquals(75, RolloutPolicy.bucket("a", 5L, "beta"));
        assertEquals(20, RolloutPolicy.bucket("test-device-xyz", 101L, "stable"));
        assertEquals(64, RolloutPolicy.bucket("00000000-0000-0000-0000-000000000001", 2L, "stable"));

        // Backend-verified count over device-0..device-299 at rollout 30 is exactly 101
        int hits = 0;
        List<Integer> firstFiveHitIndices = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            boolean in = RolloutPolicy.isInRollout("device-" + i, 200L, "stable", 30);
            if (in) {
                hits++;
                if (firstFiveHitIndices.size() < 5) firstFiveHitIndices.add(i);
            }
        }
        assertEquals(101, hits);
        assertEquals("[1, 2, 3, 4, 5]", firstFiveHitIndices.toString());

        // Boundaries 0 and 100 and determinism
        assertFalse(RolloutPolicy.isInRollout("device-1", 200L, "stable", 0));
        assertFalse(RolloutPolicy.isInRollout("device-1", 200L, "stable", -5));
        assertTrue(RolloutPolicy.isInRollout("device-1", 200L, "stable", 100));
        assertTrue(RolloutPolicy.isInRollout("device-1", 200L, "stable", 500));
        assertFalse(RolloutPolicy.isInRollout(null, 200L, "stable", 30));
        assertTrue(RolloutPolicy.isInRollout(null, 200L, "stable", 100));
        assertTrue(RolloutPolicy.isInRollout("   ", 200L, "stable", 30) == false);
        assertEquals(RolloutPolicy.bucket("device-77", 300L, "beta"), RolloutPolicy.bucket(" device-77 ", 300L, " beta "));
    }

    @Test
    public void singleClientRolloutFilterMatchesServerSideDeviceIdResultWithoutDoubleFilterShrink() throws Exception {
        String did = "device-42";
        JsonArray serverUnfilteredItems = new JsonArray();
        int[] rollouts = {0, 15, 37, 50, 73, 100};
        for (int i = 0; i < 60; i++) {
            JsonObject it = baseItem("2.0." + i, 200L + i, "active", rollouts[i % rollouts.length], false);
            serverUnfilteredItems.add(it);
        }

        // Independent server reference set computed directly from SHA-256 formula (same as backend patch-backend.mjs)
        java.util.Set<Long> serverFilteredSetForDid = new java.util.HashSet<>();
        for (int i = 0; i < serverUnfilteredItems.size(); i++) {
            JsonObject it = serverUnfilteredItems.get(i).getAsJsonObject();
            String input = did + ":android:" + it.get("versionCode").getAsLong() + ":" + it.get("channel").getAsString();
            long bucket = Long.parseLong(sha256(input).substring(0, 8), 16) % 100L;
            if (bucket < it.get("rollout").getAsInt()) {
                serverFilteredSetForDid.add(it.get("versionCode").getAsLong());
            }
        }

        // Build JSON objects for public feeds
        JsonObject unfilteredRoot = new JsonObject();
        unfilteredRoot.addProperty("version", 1);
        unfilteredRoot.add("releases", serverUnfilteredItems);
        assertTrue("Server filtered subset must be non-trivial and smaller than full feed",
                serverFilteredSetForDid.size() > 0 && serverFilteredSetForDid.size() < serverUnfilteredItems.size());

        // Client contract: request WITHOUT device_id query (client gets unfiltered rollout fields), apply RolloutPolicy ONCE.
        assertFalse(UpdateChecker.publicFeedUrl("https://box.lunath.cn").contains("device_id"));
        List<UpdateChecker.Release> unfilteredParsed = UpdateChecker.parseReleases(unfilteredRoot.toString());
        java.util.Set<Long> clientSingleFilterSet = new java.util.HashSet<>();
        for (UpdateChecker.Release r : unfilteredParsed) {
            if (UpdatePolicy.evaluate(1L, "1.0.0", r, did).prompt) {
                clientSingleFilterSet.add(r.versionCode);
            }
        }
        assertEquals("Client single-filtering unfiltered public feed with its persistent ID must match server device_id filter 1:1",
                serverFilteredSetForDid, clientSingleFilterSet);

        // Show why applying two DIFFERENT identity filters in series (e.g. server device_id vs mismatched local id) is wrong:
        // our URL contract (no device_id param) prevents the server from pre-filtering a different identity set.
        String otherDid = null;
        java.util.Set<Long> wrongDoubleFilterSet = null;
        for (int k = 1000; k < 20000; k++) {
            String cand = "mismatched-local-id-" + k;
            java.util.Set<Long> wrongSet = new java.util.HashSet<>();
            for (long vc : serverFilteredSetForDid) {
                String input = cand + ":android:" + vc + ":stable";
                long bucket = Long.parseLong(sha256(input).substring(0, 8), 16) % 100L;
                int rollout = rollouts[(int) (vc - 200L) % rollouts.length];
                if (bucket < rollout) {
                    wrongSet.add(vc);
                }
            }
            if (wrongSet.size() < serverFilteredSetForDid.size()) {
                otherDid = cand;
                wrongDoubleFilterSet = wrongSet;
                break;
            }
        }
        assertNotNull("Found a mismatched identity example proving series double-filtering shrinks audience", otherDid);
        assertTrue(wrongDoubleFilterSet.size() < serverFilteredSetForDid.size());
    }

    @Test
    public void rollbackMappedPublicItemAllowsDowngradeForAffectedDevicesOnly() {
        JsonObject rb = baseItem("1.0.0", 100L, "active", 100, false);
        rb.addProperty("isRollback", true);
        rb.addProperty("rollbackTarget", "2.0.0");       // Backend puts BAD version string here
        rb.addProperty("rollbackFromVersionCode", 200L); // Backend puts BAD versionCode here
        rb.addProperty("notes", "安全回退至 1.0.0");

        // Device on bad build 2.0.0 (versionCode 200)
        UpdateChecker.Evaluation bad200 = UpdateChecker.evaluateFeed(feed(rb), 200L, "2.0.0", "dev-1");
        assertTrue(bad200.hasPrompt());
        assertTrue(bad200.decision.rollback);
        assertEquals("Must install package version (1.0.0), not misread rollbackTarget (2.0.0)",
                "1.0.0", bad200.release.version);
        assertEquals(100L, bad200.release.versionCode);
        assertEquals("2.0.0", bad200.release.rollbackTarget);
        assertEquals(200L, bad200.release.rollbackFromVersionCode);
        assertEquals("https://box.lunath.cn/releases/LunathBox-1.0.0.apk", bad200.release.apkUrl);

        // Device on newer affected build 2.1.0 (210) also gets downgrade
        UpdateChecker.Evaluation bad210 = UpdateChecker.evaluateFeed(feed(rb), 210L, "2.1.0", "dev-1");
        assertTrue(bad210.hasPrompt());
        assertTrue(bad210.decision.rollback);

        // Device already on rollback target 100 gets NO prompt
        assertFalse(UpdateChecker.evaluateFeed(feed(rb), 100L, "1.0.0", "dev-1").hasPrompt());

        // Device older than target (50 < 100) gets normal upgrade prompt, not marked as downgrade
        UpdateChecker.Evaluation older = UpdateChecker.evaluateFeed(feed(rb), 50L, "0.9.0", "dev-1");
        assertTrue(older.hasPrompt());
        assertFalse(older.decision.rollback);

        // Normal non-rollback lower versionCode never prompts downgrade
        assertFalse(UpdateChecker.evaluateFeed(feed(baseItem("1.0.0", 100L, "active", 100, false)), 200L, "2.0.0", "dev-1").hasPrompt());

        // Rollback with forceUpdate true is non-cancelable too
        rb.addProperty("forceUpdate", true);
        UpdateChecker.Evaluation forceRb = UpdateChecker.evaluateFeed(feed(rb), 200L, "2.0.0", "dev-1");
        assertTrue(forceRb.hasPrompt() && forceRb.decision.rollback && !forceRb.decision.cancelableDialog);

        // Legacy versionName-only fallback comparison still works when versionCode absent (0)
        String legacy = "[{\"platform\":\"android\",\"version\":\"1.2.0\",\"url\":\"" + APK_URL
                + "\",\"sha256\":\"" + GOOD_SHA + "\",\"size\":1000,\"status\":\"active\"}]";
        assertTrue(UpdateChecker.evaluateFeed(legacy, 1L, "1.0.0", "dev-1").hasPrompt());
        assertFalse(UpdateChecker.evaluateFeed(legacy, 1L, "1.2.0", "dev-1").hasPrompt());
    }

    @Test
    public void isApkUrlRejectsLoopbackNonApkQuerySpoofAndCredentials() {
        assertTrue(UpdateChecker.isApkUrl("https://box.lunath.cn/a/Lunath.apk"));
        assertTrue(UpdateChecker.isApkUrl("http://192.168.1.10:8080/a/m.apk?token=abc&x=1"));
        assertTrue(UpdateChecker.isApkUrl("https://box.lunath.cn/m.apk?f=evil.exe"));
        assertTrue(UpdateChecker.isApkUrl("https://box.lunath.cn/App.APK"));

        String[] bad = {
                "https://box.lunath.cn/setup.exe",
                "https://box.lunath.cn/download?file=app.apk",
                "https://box.lunath.cn/app.apk.exe",
                "https://localhost/app.apk",
                "https://sub.localhost/app.apk",
                "http://127.0.0.1/app.apk",
                "http://127.8.8.8:8080/app.apk",
                "http://0.0.0.0/app.apk",
                "http://[::1]/app.apk",
                "http://[0:0:0:0:0:0:0:1]:8080/app.apk",
                "ftp://box.lunath.cn/app.apk",
                "file:///sdcard/app.apk",
                "https://user:pass@box.lunath.cn/app.apk",
                "", null, "not a url", "https://box.lunath.cn/a b.apk"
        };
        for (String u : bad) {
            assertFalse("Should reject URL: " + u, UpdateChecker.isApkUrl(u));
        }
    }

    @Test
    public void badShaOrBadSizeRejectedBeforePromptAndBeforeNetworkDownload() {
        String[] badShas = {"", "abc", GOOD_SHA.substring(0, 63), GOOD_SHA.substring(0, 63) + "z"};
        for (String s : badShas) {
            JsonObject it = baseItem("2.0.0", 200, "active", 100, false);
            it.addProperty("sha256", s);
            assertFalse(UpdateChecker.evaluateFeed(feed(it), 1L, "1.0.0", "dev").hasPrompt());
        }

        long[] badSizes = {0L, -1L, -500L};
        for (long sz : badSizes) {
            JsonObject it = baseItem("2.0.0", 200, "active", 100, false);
            it.addProperty("size", sz);
            assertFalse(UpdateChecker.evaluateFeed(feed(it), 1L, "1.0.0", "dev").hasPrompt());
        }

        // validateDownloadSpec must throw IOException synchronously offline (never opens connection)
        UpdateChecker.Release loopback = new UpdateChecker.Release();
        loopback.apkUrl = "http://127.0.0.1/app.apk";
        loopback.sha256 = GOOD_SHA;
        loopback.size = 100L;

        UpdateChecker.Release badHash = new UpdateChecker.Release();
        badHash.apkUrl = APK_URL;
        badHash.sha256 = "deadbeef";
        badHash.size = 100L;

        UpdateChecker.Release badSz = new UpdateChecker.Release();
        badSz.apkUrl = APK_URL;
        badSz.sha256 = GOOD_SHA;
        badSz.size = 0L;

        for (UpdateChecker.Release r : new UpdateChecker.Release[]{null, loopback, badHash, badSz}) {
            try {
                UpdateChecker.validateDownloadSpec(r);
                fail("Expected IOException from validateDownloadSpec");
            } catch (java.io.IOException expected) {
                // verified offline rejection
            }
        }
    }

    @Test
    public void verifyDownloadedFileDeletesBadShaAndBadSizePackagesAndKeepsValid() throws Exception {
        byte[] content = "Lunath Box Android signed APK payload bytes".getBytes(StandardCharsets.UTF_8);
        String goodHash = sha256(new String(content, StandardCharsets.ISO_8859_1));
        // Use real hex from byte digest directly for clarity
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest(content)) sb.append(String.format(java.util.Locale.US, "%02x", b & 0xff));
        String realHash = sb.toString();

        // 1) Corrupt SHA-256 with matching size -> deleted
        File f1 = temp.newFile("bad-sha.apk");
        try (FileOutputStream out = new FileOutputStream(f1)) {
            out.write(content);
        }
        UpdateChecker.Verification v1 = UpdateChecker.verifyDownloadedFile(f1, content.length, sha256("different bytes"));
        assertFalse(v1.ok);
        assertEquals("sha256_mismatch", v1.reason);
        assertFalse("Bad SHA APK must be deleted", f1.exists());

        // 2) Size mismatch -> deleted even with matching SHA of original content
        File f2 = temp.newFile("bad-size.apk");
        try (FileOutputStream out = new FileOutputStream(f2)) {
            out.write(content);
        }
        UpdateChecker.Verification v2 = UpdateChecker.verifyDownloadedFile(f2, content.length + 10, realHash);
        assertFalse(v2.ok);
        assertEquals("size_mismatch", v2.reason);
        assertFalse("Wrong size APK must be deleted", f2.exists());

        // 3) Correct size and SHA (uppercase hex tolerated) -> kept
        File f3 = temp.newFile("good.apk");
        try (FileOutputStream out = new FileOutputStream(f3)) {
            out.write(content);
        }
        UpdateChecker.Verification v3 = UpdateChecker.verifyDownloadedFile(f3, content.length, realHash.toUpperCase(java.util.Locale.US));
        assertTrue(v3.ok);
        assertEquals("ok", v3.reason);
        assertTrue(f3.exists());
        assertEquals(content.length, f3.length());

        // 4) Missing file -> clean false result without exception
        UpdateChecker.Verification v4 = UpdateChecker.verifyDownloadedFile(new File(temp.getRoot(), "missing.apk"), 100, realHash);
        assertFalse(v4.ok);
    }

    @Test
    public void publicFeedObjectParsesReleasesArrayNotRootVersionContainer() {
        JsonObject it = baseItem("2.0.0", 200, "active", 100, false);
        List<UpdateChecker.Release> list = UpdateChecker.parseReleases(feed(it));
        assertEquals("Container object with version=1 must not be extracted as a release", 1, list.size());
        assertEquals(200L, list.get(0).versionCode);
        assertEquals(GOOD_SHA, list.get(0).sha256);
        assertEquals("stable", list.get(0).channel);

        assertNull(UpdateChecker.findAndroidRelease("{\"releases\":[{\"platform\":\"windows\",\"version\":\"2.0.0\",\"url\":\"https://box.lunath.cn/setup.exe\"}]}"));
    }

    @Test
    public void appVersionNameAndVersionCodeRemainUnchangedAt100() throws Exception {
        File gradleFile = new File("build.gradle");
        if (!gradleFile.exists()) {
            gradleFile = new File("app/build.gradle");
        }
        assertTrue("app/build.gradle must exist (cwd=" + new File(".").getAbsolutePath() + ")", gradleFile.exists());
        String txt = new String(Files.readAllBytes(gradleFile.toPath()), StandardCharsets.UTF_8);
        assertTrue(Pattern.compile("versionCode\\s+1\\b").matcher(txt).find());
        assertTrue(Pattern.compile("versionName\\s+'1\\.0\\.0'").matcher(txt).find());
        assertFalse(Pattern.compile("versionCode\\s+(?!1\\b)\\d+").matcher(txt).find());
    }
}
