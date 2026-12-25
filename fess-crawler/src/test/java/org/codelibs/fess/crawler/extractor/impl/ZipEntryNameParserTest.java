/*
 * Copyright 2012-2025 CodeLibs Project and the Others.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND,
 * either express or implied. See the License for the specific language
 * governing permissions and limitations under the License.
 */
package org.codelibs.fess.crawler.extractor.impl;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.codelibs.fess.crawler.container.StandardCrawlerContainer;
import org.codelibs.fess.crawler.entity.ExtractData;
import org.codelibs.fess.crawler.helper.impl.MimeTypeHelperImpl;
import org.dbflute.utflute.core.PlainTestCase;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;

/**
 * Entry names of ZIP files that are written in a legacy charset, without the UTF-8 flag.
 */
public class ZipEntryNameParserTest extends PlainTestCase {

    private static final Charset CP932 = Charset.forName("windows-31j");

    private TikaExtractor tikaExtractor;

    @Override
    @BeforeEach
    protected void setUp(final TestInfo testInfo) throws Exception {
        super.setUp(testInfo);
        final StandardCrawlerContainer container = new StandardCrawlerContainer().singleton("mimeTypeHelper", MimeTypeHelperImpl.class)
                .singleton("tikaExtractor", TikaExtractor.class);
        tikaExtractor = container.getComponent("tikaExtractor");
    }

    @Test
    public void test_shortJapaneseNames() throws Exception {
        final String[] names = { "帳票.txt", "名簿.pdf", "台帳.xlsx" };
        assertNames(zip(CP932, names), "a.zip", names);
    }

    @Test
    public void test_shortJapaneseNamesInDirectories() throws Exception {
        final String[] names = { "総務/帳票.txt", "総務/名簿.pdf", "経理/台帳.xlsx" };
        assertNames(zip(CP932, names), "a.zip", names);
    }

    @Test
    public void test_twoNames() throws Exception {
        final String[] names = { "帳票.txt", "台帳.txt" };
        assertNames(zip(CP932, names), "a.zip", names);
    }

    /** A file compressed on its own gives the archive the same name. */
    @Test
    public void test_singleNameOfArchive() throws Exception {
        for (final String stem : new String[] { "帳票", "台帳", "規則" }) {
            assertNames(zip(CP932, stem + ".txt"), stem + ".zip", stem + ".txt");
        }
    }

    @Test
    public void test_singleShortName() throws Exception {
        for (final String name : new String[] { "写真.txt", "図面.pdf", "予算案.xlsx" }) {
            assertNames(zip(CP932, name), "a.zip", name);
        }
    }

    /** The detector takes a single name of these kanji for Mac Roman, Mac Cyrillic or CP866. */
    @Test
    public void test_singleKanjiNameTakenForLetters() throws Exception {
        for (final String name : new String[] { "仕様.txt", "基準.txt", "相談.txt", "稟議.txt", "規則.txt" }) {
            assertNames(zip(CP932, name), "a.zip", name);
        }
    }

    /** Names of other charsets whose bytes can be read as Shift_JIS kanji too. */
    @Test
    public void test_namesThatLookLikeShiftJisKanji() throws Exception {
        // words as they are usually written
        assertNames(zip(Charset.forName("IBM866"), "тест.txt"), "a.zip", "тест.txt");
        assertNames(zip(Charset.forName("IBM866"), "фото.txt"), "a.zip", "фото.txt");
        assertNames(zip(Charset.forName("IBM866"), "РечиПути.txt"), "a.zip", "РечиПути.txt");
        // one of the kanji is not in JIS X 0208
        assertNames(zip(Charset.forName("x-MacCyrillic"), "СанПиН.txt"), "a.zip", "СанПиН.txt");
        // a Latin letter is beside the kanji
        assertNames(zip(Charset.forName("x-MacRoman"), "Brûlée.txt"), "a.zip", "Brûlée.txt");
        // a single kanji
        assertNames(zip(Charset.forName("x-MacRoman"), "ún.txt"), "a.zip", "ún.txt");
        // the GBK reading is preferred to the detected charset
        assertNames(zip(Charset.forName("GBK"), "橋揷.txt"), "a.zip", "橋揷.txt");
    }

    @Test
    public void test_veryLongCamelCaseName() throws Exception {
        // 56,000 bytes of CamelCase words, which a backtracking pattern cannot match without a stack overflow
        final String name = "РечиПути".repeat(7000) + ".txt";
        assertNames(zip(Charset.forName("IBM866"), name), "a.zip", name);
    }

    @Test
    public void test_latinNames() throws Exception {
        final Charset cp850 = Charset.forName("IBM850");
        final String[] names = { "Übersicht.txt", "Änderungen.txt", "Kündigung.txt" };
        assertNames(zip(cp850, names), "a.zip", names);
    }

    @Test
    public void test_utf8NamesBesideLegacyNames() throws Exception {
        final Map<String, byte[]> entries = new LinkedHashMap<>();
        for (final String name : new String[] { "帳票.txt", "名簿.txt", "台帳.txt" }) {
            entries.put(name, name.getBytes(CP932));
        }
        // written without the UTF-8 flag, as some tools do
        entries.put("打ち合わせ.txt", "打ち合わせ.txt".getBytes(StandardCharsets.UTF_8));
        assertNames(zip(entries), "a.zip", entries.keySet().toArray(String[]::new));
    }

    /** 通知 and 目录 in GBK are valid UTF-8 as well. */
    @Test
    public void test_gbkNamesThatAreValidUtf8() throws Exception {
        final Charset gbk = Charset.forName("GBK");
        final String[] names = { "通知.txt", "目录.txt", "合同.txt" };
        assertNames(zip(gbk, names), "a.zip", names);
    }

    @Test
    public void test_utf8NamesWithoutFlag() throws Exception {
        final Map<String, byte[]> entries = new LinkedHashMap<>();
        for (final String name : new String[] { "отчет.txt", "план.txt", "Übersicht.txt" }) {
            entries.put(name, name.getBytes(StandardCharsets.UTF_8));
        }
        assertNames(zip(entries), "a.zip", entries.keySet().toArray(String[]::new));
    }

    /** UTF-8 names of two-byte characters without the flag, added to an archive of another charset. */
    @Test
    public void test_twoByteUtf8NamesBesideLegacyName() throws Exception {
        final Map<String, byte[]> entries = new LinkedHashMap<>();
        for (final String name : new String[] { "отчет.txt", "договор.txt", "бюджет.txt" }) {
            entries.put(name, name.getBytes(StandardCharsets.UTF_8));
        }
        entries.put("請求書.txt", "請求書.txt".getBytes(CP932));
        assertNames(zip(entries), "a.zip", entries.keySet().toArray(String[]::new));
    }

    @Test
    public void test_utf8FlaggedNames() throws Exception {
        final String[] names = { "帳票.txt", "名簿.txt" };
        assertNames(zip(StandardCharsets.UTF_8, names), "a.zip", names);
    }

    @Test
    public void test_nestedZip() throws Exception {
        final String[] inner = { "帳票.txt", "名簿.txt", "台帳.txt" };
        final ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bos, Charset.forName("IBM850"))) {
            out.putNextEntry(new ZipEntry("Übersicht.zip"));
            out.write(zip(CP932, inner));
            out.closeEntry();
            out.putNextEntry(new ZipEntry("Änderungen.txt"));
            out.write("body".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
            out.putNextEntry(new ZipEntry("Kündigung.txt"));
            out.write("body".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        final String content = assertNames(bos.toByteArray(), "a.zip", inner);
        Assertions.assertTrue(content.contains("Änderungen.txt"), content);
        Assertions.assertTrue(content.contains("Kündigung.txt"), content);
    }

    private String assertNames(final byte[] zip, final String resourceName, final String... names) {
        final Map<String, String> params = new HashMap<>();
        params.put(ExtractData.RESOURCE_NAME_KEY, resourceName);
        params.put(ExtractData.CONTENT_TYPE, "application/zip");
        final String content = tikaExtractor.getText(new ByteArrayInputStream(zip), params).getContent();
        for (final String name : names) {
            Assertions.assertTrue(content.contains(name), name + " is not in: " + content);
        }
        return content;
    }

    private static byte[] zip(final Charset charset, final String... names) throws IOException {
        final Map<String, byte[]> entries = new LinkedHashMap<>();
        for (final String name : names) {
            entries.put(name, name.getBytes(charset));
        }
        if (StandardCharsets.UTF_8.equals(charset)) {
            final ByteArrayOutputStream bos = new ByteArrayOutputStream();
            try (ZipOutputStream out = new ZipOutputStream(bos, charset)) {
                for (final String name : names) {
                    out.putNextEntry(new ZipEntry(name));
                    out.write("body".getBytes(StandardCharsets.UTF_8));
                    out.closeEntry();
                }
            }
            return bos.toByteArray();
        }
        return zip(entries);
    }

    /** Writes the name bytes as they are, without the UTF-8 flag. */
    private static byte[] zip(final Map<String, byte[]> entries) throws IOException {
        final ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bos, StandardCharsets.ISO_8859_1)) {
            for (final byte[] name : entries.values()) {
                out.putNextEntry(new ZipEntry(new String(name, StandardCharsets.ISO_8859_1)));
                out.write("body".getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
        return bos.toByteArray();
    }
}
