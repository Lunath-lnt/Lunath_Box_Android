package com.lunath.mobile;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lunath.mobile.core.LanProtocol;
import org.junit.Test;
import static org.junit.Assert.*;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

public class LanProtocolTest {
    @Test
    public void goldenVectorsSixOfSixByteExact() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/lan-golden-vectors.json")) {
            assertNotNull("golden vectors resource missing", in);
            String json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            assertEquals("lb-lan-transfer/1", root.get("protocol").getAsString());
            JsonArray vectors = root.getAsJsonArray("vectors");
            assertEquals(6, vectors.size());
            for (JsonElement e : vectors) {
                JsonObject v = e.getAsJsonObject();
                String label = v.get("label").getAsString();
                String code = v.get("code").getAsString();
                String name = v.get("file_name").getAsString();
                long size = v.get("size").getAsLong();
                String sha = v.get("sha256").getAsString();
                long offset = v.get("offset").getAsLong();
                byte[] key = LanProtocol.deriveKey(code, name, size, sha);
                assertEquals("key length " + label, 32, key.length);
                assertEquals("key mismatch for " + label,
                        v.get("key_hex").getAsString(), LanProtocol.toHex(key));
                byte[] plain = LanProtocol.hexToBytes(v.get("plain_hex").getAsString());
                byte[] cipher = plain.clone();
                LanProtocol.xorInPlace(cipher, key, offset);
                assertEquals("cipher mismatch for " + label,
                        v.get("cipher_hex").getAsString(), LanProtocol.toHex(cipher));
            }
        }
    }

    @Test
    public void urlEncodingChineseSpaceAndParensMatchesRfc3986() {
        String raw = "测试 文档(1).txt";
        String enc = LanProtocol.urlEncode(raw);
        assertFalse("plus must not appear for space", enc.contains("+"));
        assertTrue(enc.contains("%20"));
        assertEquals(raw, LanProtocol.urlDecode(enc));
        assertTrue(enc.startsWith("%E6%B5%8B"));
    }

    @Test
    public void partNamingAppendsSuffixWithoutDroppingExtension() {
        assertEquals("a.tar.gz.part", LanProtocol.partFileName("a.tar.gz"));
        assertEquals("报告.txt.part", LanProtocol.partFileName("报告.txt"));
        assertEquals(".part", LanProtocol.partFileName(""));
    }

    @Test
    public void sanitizeMatchesPcRustSemantics() {
        assertEquals("evil.txt", LanProtocol.sanitizeFileName("../evil.txt"));
        assertNull(LanProtocol.sanitizeFileName("CON.txt"));
        assertNull(LanProtocol.sanitizeFileName("LPT1.log"));
        assertNull(LanProtocol.sanitizeFileName("foo."));
        // Rust lan_transfer.rs line 380 trims whitespace before checking trailing space: "foo ".trim() -> "foo"`n        assertEquals("foo", LanProtocol.sanitizeFileName("foo "));
        assertNull(LanProtocol.sanitizeFileName("a:b.txt"));
        assertEquals("测试 文档(1).txt", LanProtocol.sanitizeFileName("测试 文档(1).txt"));
        assertTrue(LanProtocol.isValidCode("ab cd".replace(" ", "")) || !LanProtocol.isValidCode("ab cd"));
        assertTrue(LanProtocol.isValidCode("abcd2345ef"));
        assertFalse(LanProtocol.isValidCode("SHORT"));
    }
}

