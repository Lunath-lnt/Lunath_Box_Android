package com.lunath.mobile;

import org.junit.Test;
import static org.junit.Assert.*;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class LocaleConsistencyTest {
    private static final String[] DIRS = {"values", "values-en", "values-zh-rTW", "values-ja", "values-de", "values-fr"};
    private static final Pattern CJK = Pattern.compile("[\\u4e00-\\u9fff]");

    private File findBase(String rel) {
        File f = new File(rel);
        if (f.exists()) return f;
        return new File("app/" + rel);
    }

    @Test
    public void sixLocaleXmlFilesShareExactKeysAndNoCjkInForeignLocales() throws Exception {
        Map<String, Set<String>> keysByDir = new HashMap<>();
        Set<String> defaultKeys = null;
        for (String dir : DIRS) {
            File xml = new File(findBase("src/main/res/" + dir), "strings.xml");
            assertTrue("missing " + xml.getAbsolutePath(), xml.isFile());
            DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
            dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            Document doc = dbf.newDocumentBuilder().parse(xml);
            NodeList nodes = doc.getElementsByTagName("string");
            Set<String> keys = new HashSet<>();
            Map<String, String> vals = new HashMap<>();
            for (int i = 0; i < nodes.getLength(); i++) {
                Element el = (Element) nodes.item(i);
                String k = el.getAttribute("name");
                String v = el.getTextContent();
                assertNotNull(k);
                assertFalse("empty value for " + k + " in " + dir, v.trim().isEmpty());
                assertFalse("duplicate key " + k, keys.contains(k));
                keys.add(k);
                vals.put(k, v);
            }
            assertTrue("empty locale " + dir, keys.size() > 100);
            keysByDir.put(dir, keys);
            if (dir.equals("values")) {
                defaultKeys = keys;
            } else {
                assertEquals("keys mismatch in " + dir, defaultKeys, keys);
            }
            if (!dir.equals("values") && !dir.equals("values-zh-rTW")) {
                for (Map.Entry<String, String> e : vals.entrySet()) {
                    assertFalse("CJK char leaked into " + dir + " key " + e.getKey() + ": " + e.getValue(),
                            CJK.matcher(e.getValue()).find());
                }
            }
        }
    }

    @Test
    public void javaSourcesContainNoChineseInStringLiterals() throws Exception {
        File javaRoot = findBase("src/main/java");
        assertTrue(javaRoot.isDirectory());
        List<Path> javaFiles = new ArrayList<>();
        Files.walk(javaRoot.toPath()).filter(p -> p.toString().endsWith(".java")).forEach(javaFiles::add);
        assertFalse(javaFiles.isEmpty());

        List<String> offenders = new ArrayList<>();
        for (Path p : javaFiles) {
            String src = new String(Files.readAllBytes(p), java.nio.charset.StandardCharsets.UTF_8);
            // Linear lexical scanner (zero regex recursion): handles URLs with // inside string
            // literals and quotes inside comments without cross-line mis-pairing.
            int i = 0, n = src.length();
            while (i < n) {
                char c = src.charAt(i);
                if (c == '/' && i + 1 < n && src.charAt(i + 1) == '/') {
                    i += 2;
                    while (i < n && src.charAt(i) != '\n') i++;
                } else if (c == '/' && i + 1 < n && src.charAt(i + 1) == '*') {
                    i += 2;
                    while (i + 1 < n && !(src.charAt(i) == '*' && src.charAt(i + 1) == '/')) i++;
                    i = Math.min(n, i + 2);
                } else if (c == '"') {
                    int start = i;
                    i++;
                    while (i < n && src.charAt(i) != '"') {
                        if (src.charAt(i) == '\\') i += 2; else i++;
                    }
                    i = Math.min(n, i + 1);
                    String lit = src.substring(start, i);
                    if (CJK.matcher(lit).find()) {
                        offenders.add(p.getFileName() + ": " + lit);
                    }
                } else if (c == '\'') {
                    i++;
                    while (i < n && src.charAt(i) != '\'') {
                        if (src.charAt(i) == '\\') i += 2; else i++;
                    }
                    i = Math.min(n, i + 1);
                } else {
                    i++;
                }
            }
        }
        assertTrue("Chinese literals found in Java code: " + offenders, offenders.isEmpty());
    }
}

