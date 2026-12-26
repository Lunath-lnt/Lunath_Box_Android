package com.lunath.mobile;

import com.lunath.mobile.core.LanClient;
import com.lunath.mobile.core.LanProtocol;
import com.lunath.mobile.core.LanTransferServer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.*;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public class LanTransferIntegrationTest {
    private Path temp;
    private LanTransferServer server;
    private File receiveDir;

    @Before
    public void setup() throws Exception {
        temp = Files.createTempDirectory("lb-lan-test");
        receiveDir = temp.resolve("recv").toFile();
        receiveDir.mkdirs();
        server = new LanTransferServer("K9M2P7Q4R8", receiveDir, "TestPC", new LanTransferServer.Callback() {
            @Override public void onReceiveComplete(String name, long size, long durationMs, double speedMbps, boolean success, String error) {}
            @Override public void onServerStateChanged(boolean running, int port) {}
        });
        assertTrue(server.start());
        assertTrue(server.getPort() >= 52712 && server.getPort() <= 52720);
    }

    @After
    public void tearDown() throws Exception {
        if (server != null) server.stop();
        Files.walk(temp).sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
            try { Files.deleteIfExists(p); } catch (Exception ignored) {}
        });
    }

    private File makeFile(String name, int size) throws IOException {
        File f = temp.resolve(name).toFile();
        byte[] buf = new byte[size];
        for (int i = 0; i < size; i++) buf[i] = (byte) ((i * 31) % 251);
        try (FileOutputStream out = new FileOutputStream(f)) { out.write(buf); }
        return f;
    }

    @Test
    public void endToEndChineseFileRoundTripAndConflictPolicies() throws Exception {
        File src = makeFile("测试 文档(1) 原文件.bin", 2_500_000);
        String code = "K9M2P7Q4R8";
        double rtt = LanClient.ping("127.0.0.1", server.getPort(), code);
        assertTrue(rtt >= 0);
        double speedDl = LanClient.speedTestDownload("127.0.0.1", server.getPort(), code, 1048576);
        assertTrue(speedDl > 0.1);

        LanClient.SendResult r = LanClient.sendFile(src, "测试 文档(1).bin", "127.0.0.1", server.getPort(), code, "error", null);
        assertTrue(r.success);
        File received = new File(receiveDir, "测试 文档(1).bin");
        assertTrue(received.exists());
        assertEquals(LanProtocol.sha256File(src), LanProtocol.sha256File(received));
        assertTrue(r.speedMbps > 0.5);

        // Same name with on_conflict=error -> TargetExistsException (409)
        boolean threw = false;
        try {
            LanClient.sendFile(src, "测试 文档(1).bin", "127.0.0.1", server.getPort(), code, "error", null);
        } catch (LanClient.TargetExistsException e) {
            threw = true;
        }
        assertTrue("409 target_exists expected", threw);

        // Same name with on_conflict=skip -> skipped
        LanClient.SendResult sk = LanClient.sendFile(src, "测试 文档(1).bin", "127.0.0.1", server.getPort(), code, "skip", null);
        assertTrue(sk.success && sk.skippedTarget);

        // Same name with on_conflict=rename -> creates (1)
        LanClient.SendResult rn = LanClient.sendFile(src, "测试 文档(1).bin", "127.0.0.1", server.getPort(), code, "rename", null);
        assertTrue(rn.success);
        assertEquals("测试 文档(1) (1).bin", rn.targetName);
    }

    @Test
    public void resumeFromExistingPartUsesPrepareNextOffset() throws Exception {
        File src = makeFile("resume_test.bin", 3_200_000);
        // Pre-seed a 1MiB plaintext .part representing an interrupted previous transfer
        byte[] full = Files.readAllBytes(src.toPath());
        File part = new File(receiveDir, LanProtocol.partFileName("resume_test.bin"));
        try (FileOutputStream out = new FileOutputStream(part)) {
            out.write(full, 0, LanProtocol.CHUNK_SIZE);
        }
        LanClient.SendResult r = LanClient.sendFile(src, "resume_test.bin", "127.0.0.1", server.getPort(), "K9M2P7Q4R8", "rename", null);
        assertTrue(r.success);
        assertEquals(LanProtocol.CHUNK_SIZE, r.resumedFromOffset);
        assertEquals(LanProtocol.sha256File(src), LanProtocol.sha256File(new File(receiveDir, "resume_test.bin")));
    }

    @Test
    public void invalidCodeLocksAfterFiveFailures() throws Exception {
        int firstNon401 = -1;
        for (int i = 0; i < 7; i++) {
            try {
                LanClient.ping("127.0.0.1", server.getPort(), "WRONGCODE99");
            } catch (IOException e) {
                if (e.getMessage() != null && e.getMessage().contains("429")) {
                    firstNon401 = i;
                    break;
                }
            }
        }
        assertEquals(5, firstNon401);
        // Locked even with correct code until timeout
        try {
            LanClient.ping("127.0.0.1", server.getPort(), "K9M2P7Q4R8");
            fail("Expected 429 lock");
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("429"));
        }
    }
}
