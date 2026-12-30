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

import org.apache.tika.sax.XHTMLContentHandler;
import org.xml.sax.SAXException;
import org.xml.sax.ContentHandler;
import org.apache.tika.mime.MediaType;
import org.apache.tika.exception.TikaException;
import java.util.Set;
import java.util.Collections;
import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.io.StringWriter;
import java.io.UnsupportedEncodingException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.CRC32;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.tika.io.TikaInputStream;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.parser.ParseContext;
import org.apache.tika.parser.Parser;
import org.apache.tika.parser.ocr.TesseractOCRConfig;
import org.apache.tika.parser.ocr.TesseractOCRParser;
import org.apache.tika.parser.pdf.PDFParserConfig;
import org.codelibs.core.io.CloseableUtil;
import org.codelibs.core.io.ResourceUtil;
import org.codelibs.fess.crawler.Constants;
import org.codelibs.fess.crawler.container.StandardCrawlerContainer;
import org.codelibs.fess.crawler.entity.ExtractData;
import org.codelibs.fess.crawler.exception.CrawlerSystemException;
import org.codelibs.fess.crawler.exception.ExtractException;
import org.codelibs.fess.crawler.extractor.ExtractorFactory;
import org.codelibs.fess.crawler.helper.impl.MimeTypeHelperImpl;
import org.dbflute.utflute.core.PlainTestCase;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;

import com.sun.net.httpserver.HttpServer;

/**
 * @author shinsuke
 *
 */
public class TikaExtractorTest extends PlainTestCase {
    private static final Logger logger = LogManager.getLogger(TikaExtractorTest.class);

    public TikaExtractor tikaExtractor;

    @Override
    protected void setUp(final TestInfo testInfo) throws Exception {
        super.setUp(testInfo);

        StandardCrawlerContainer container = new StandardCrawlerContainer();
        container.singleton("mimeTypeHelper", MimeTypeHelperImpl.class)
                .singleton("tikaExtractor", TikaExtractor.class)
                .<ExtractorFactory> singleton("extractorFactory", ExtractorFactory.class, factory -> {
                    TikaExtractor tikaExtractor = container.getComponent("tikaExtractor");
                    factory.addExtractor("text/plain", tikaExtractor);
                    factory.addExtractor("text/html", tikaExtractor);
                })//
        ;

        tikaExtractor = container.getComponent("tikaExtractor");
    }

    @Test
    public void test_getText_retryWithoutTheOcr_whenTheImageIsRejected() {
        // Tika 4.3 throws this from the OCR parser for an image that Tesseract cannot read
        tikaExtractor.parser = new AbstractParserStub() {
            private int count;

            @Override
            public void parse(final TikaInputStream stream, final ContentHandler handler, final Metadata metadata,
                    final ParseContext context) throws TikaException, SAXException {
                if (count++ == 0) {
                    metadata.add("dc:title", "of the failed parse");
                    throw new TikaException("TesseractOCRParser input is not an image tesseract accepts");
                }
                metadata.add("dc:title", "of the retry");
                final XHTMLContentHandler xhtml = new XHTMLContentHandler(handler, metadata);
                xhtml.startDocument();
                xhtml.element("p", "retried");
                xhtml.endDocument();
            }
        };
        final Map<String, String> params = new HashMap<>();
        params.put(ExtractData.RESOURCE_NAME_KEY, "a.png");
        params.put(ExtractData.CONTENT_TYPE, "image/png");

        final ExtractData extractData = tikaExtractor.getText(new ByteArrayInputStream(new byte[] { 1 }), params);

        assertEquals("retried", extractData.getContent().trim());
        // the values of the parse that failed are dropped
        assertEquals(1, extractData.getValues("dc:title").length);
        assertEquals("of the retry", extractData.getValues("dc:title")[0]);
    }

    private abstract static class AbstractParserStub implements Parser {
        private static final long serialVersionUID = 1L;

        @Override
        public Set<MediaType> getSupportedTypes(final ParseContext context) {
            return Collections.singleton(MediaType.image("png"));
        }
    }

    @Test
    public void test_getTika_text() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/test.txt");
        final ExtractData extractData = tikaExtractor.getText(in, null);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
    }

    @Test
    public void test_getTika_text_sjis() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/test_sjis.txt");
        Map<String, String> params = new HashMap<>();
        params.put("Content-Type", "text/plain");
        final ExtractData extractData = tikaExtractor.getText(in, params);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
    }

    // TODO tika needs to support pdfbox 2.0
    //    public void test_getTika_pdf() {
    //        final InputStream in = ResourceUtil
    //                .getResourceAsStream("extractor/test.pdf");
    //        final ExtractData extractData = tikaExtractor.getText(in, null);
    //        final String content = extractData.getContent();
    //        CloseableUtil.closeQuietly(in);
    //        logger.info(content);
    //        assertTrue(content.contains("テスト"));
    //    }

    // the password of test_pass.pdf is "pass"; the PasswordProvider of the parse context hands it to Tika
    @Test
    public void test_getTika_pdf_pass() {
        final Map<String, String> params = new HashMap<>();
        params.put(ExtractData.URL, "http://example.com/test_pass.pdf");
        try {
            tikaExtractor.getText(ResourceUtil.getResourceAsStream("extractor/test_pass.pdf"), params);
            fail();
        } catch (final ExtractException e) {
            logger.info(e.getMessage());
        }

        tikaExtractor.addPassword(".*test_pass.pdf", "pass");
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/test_pass.pdf");
        final String content = tikaExtractor.getText(in, params).getContent();
        CloseableUtil.closeQuietly(in);
        assertTrue(content.contains("テスト"));
    }

    @Test
    public void test_getTika_html() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/test_utf8.html");
        final ExtractData extractData = tikaExtractor.getText(in, null);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
    }

    @Test
    public void test_getTika_html_sjis() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/test_sjis.html");
        final ExtractData extractData = tikaExtractor.getText(in, null);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
    }

    @Test
    public void test_getTika_html_fragment() {
        final String htmlFragment = "<p>これはテストです</p><div>追加テキスト</div>";
        final InputStream in = new ByteArrayInputStream(htmlFragment.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        final ExtractData extractData = tikaExtractor.getText(in, null);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("これはテストです"));
        assertTrue(content.contains("追加テキスト"));
    }

    @Test
    public void test_getTika_html_fragment_strip_tags() {
        final String htmlFragment =
                "<p style=\"text-align: right;\"><button class=\"aui-button\">Create</button></p><h2>Title</h2><table><tr><td>Cell</td></tr></table>";
        final InputStream in = new ByteArrayInputStream(htmlFragment.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        final Map<String, String> params = new HashMap<>();
        params.put(TikaExtractor.STRIP_HTML_TAGS, "true");
        final ExtractData extractData = tikaExtractor.getText(in, params);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        // Log detected content type for debugging
        final String contentType =
                extractData.getValues(ExtractData.CONTENT_TYPE) != null ? String.join(",", extractData.getValues(ExtractData.CONTENT_TYPE))
                        : "null";
        logger.info("Detected content type: {}", contentType);
        logger.info("Stripped content: {}", content);
        assertFalse(content.contains("<"));
        assertFalse(content.contains(">"));
        assertTrue(content.contains("Create"));
        assertTrue(content.contains("Title"));
        assertTrue(content.contains("Cell"));
    }

    @Test
    public void test_getTika_html_fragment_strip_tags_disabled() {
        final String htmlFragment = "<p style=\"text-align: right;\"><button class=\"aui-button\">Create</button></p><h2>Title</h2>";
        final InputStream in = new ByteArrayInputStream(htmlFragment.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        // No STRIP_HTML_TAGS param - default behavior
        final ExtractData extractData = tikaExtractor.getText(in, null);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info("Content without stripping: {}", content);
        // Content may or may not contain tags depending on Tika's behavior
        assertTrue(content.contains("Create"));
        assertTrue(content.contains("Title"));
    }

    @Test
    public void test_getTika_msword() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/msoffice/test.doc");
        final ExtractData extractData = tikaExtractor.getText(in, null);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
        for (final String key : extractData.getKeySet()) {
            logger.info("{}={}", key, String.join("|", extractData.getValues(key)));
        }
        assertEquals("4", extractData.getValues("cp:revision")[0]);
        assertEquals("こめんと", extractData.getValues("w:Comments")[0]);
        assertEquals("たぐ|さぶたいとる", String.join("|", extractData.getValues("dc:subject")));
        assertEquals("Microsoft Office Word", extractData.getValues("extended-properties:Application")[0]);
        assertEquals("sugaya", extractData.getValues("meta:last-author")[0]);
        assertEquals("太郎", extractData.getValues("dc:creator")[0]);
        assertEquals("かいしゃ", extractData.getValues("extended-properties:Company")[0]);
        assertEquals("1", extractData.getValues("xmpTPg:NPages")[0]);
        assertEquals("2009-06-26T21:41:00Z", extractData.getValues("dcterms:created")[0]);
        assertEquals("2012-05-18T22:45:00Z", extractData.getValues("dcterms:modified")[0]);
        assertEquals("3", extractData.getValues("meta:character-count")[0]);
        assertEquals("Normal", extractData.getValues("extended-properties:Template")[0]);
        assertEquals("たいとる", extractData.getValues("dc:title")[0]);
        assertEquals("3000000000", extractData.getValues("extended-properties:TotalTime")[0]);
        assertEquals("たぐ", extractData.getValues("meta:keyword")[0]);
        assertEquals("花子", extractData.getValues("extended-properties:Manager")[0]);
        assertEquals("ぶんるい", extractData.getValues("cp:category")[0]);
        assertEquals("1", extractData.getValues("meta:page-count")[0]);
        assertEquals("application/msword", extractData.getValues("Content-Type")[0]);
    }

    @Test
    public void test_getTika_mswordx() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/msoffice/test.docx");
        final ExtractData extractData = tikaExtractor.getText(in, null);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
        for (final String key : extractData.getKeySet()) {
            logger.info("{}={}", key, String.join("|", extractData.getValues(key)));
        }
        assertEquals("2", extractData.getValues("cp:revision")[0]);
        assertEquals("こめんと", extractData.getValues("dc:description")[0]);
        assertEquals("14.0000", extractData.getValues("extended-properties:AppVersion")[0]);
        assertEquals("1", extractData.getValues("meta:paragraph-count")[0]);
        assertEquals("太郎", extractData.getValues("dc:creator")[0]);
        assertEquals("かいしゃ", extractData.getValues("extended-properties:Company")[0]);
        assertEquals("2010-07-22T00:21:00Z", extractData.getValues("dcterms:created")[0]);
        assertEquals("1", extractData.getValues("meta:line-count")[0]);
        assertEquals("2012-05-18T22:44:00Z", extractData.getValues("dcterms:modified")[0]);
        assertEquals("3", extractData.getValues("meta:character-count")[0]);
        assertEquals("じょうたい", extractData.getValues("cp:contentStatus")[0]);
        assertEquals("3", extractData.getValues("meta:character-count-with-spaces")[0]);
        assertEquals("たいとる", extractData.getValues("dc:title")[0]);
        assertEquals("2", extractData.getValues("extended-properties:TotalTime")[0]);
        assertEquals("花子", extractData.getValues("extended-properties:Manager")[0]);
        assertEquals("application/vnd.openxmlformats-officedocument.wordprocessingml.document", extractData.getValues("Content-Type")[0]);
        assertEquals("さぶたいとる|たぐ", String.join("|", extractData.getValues("dc:subject")));
        assertEquals("Microsoft Office Word", extractData.getValues("extended-properties:Application")[0]);
        assertEquals("sugaya", extractData.getValues("meta:last-author")[0]);
        assertEquals("1", extractData.getValues("xmpTPg:NPages")[0]);
        assertEquals("Normal", extractData.getValues("extended-properties:Template")[0]);
        assertEquals("None", extractData.getValues("extended-properties:DocSecurityString")[0]);
        assertEquals("たぐ", extractData.getValues("meta:keyword")[0]);
        assertEquals("ぶんるい", extractData.getValues("cp:category")[0]);
        assertEquals("1", extractData.getValues("meta:page-count")[0]);
        assertEquals("かいしゃ", extractData.getValues("dc:publisher")[0]);
    }

    @Test
    public void test_getTika_msexcel() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/msoffice/test.xls");
        final ExtractData extractData = tikaExtractor.getText(in, null);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
        for (final String key : extractData.getKeySet()) {
            logger.info("{}={}", key, String.join("|", extractData.getValues(key)));
        }
        assertEquals("こめんと", extractData.getValues("w:Comments")[0]);
        assertEquals("たぐ|さぶたいとる", String.join("|", extractData.getValues("dc:subject")));
        assertEquals("Microsoft Excel", extractData.getValues("extended-properties:Application")[0]);
        assertEquals("sugaya", extractData.getValues("meta:last-author")[0]);
        assertEquals("太郎", extractData.getValues("dc:creator")[0]);
        assertEquals("かいしゃ", extractData.getValues("extended-properties:Company")[0]);
        assertEquals("1997-01-08T22:48:59Z", extractData.getValues("dcterms:created")[0]);
        assertEquals("2012-05-18T22:48:52Z", extractData.getValues("dcterms:modified")[0]);
        assertEquals("たいとる", extractData.getValues("dc:title")[0]);
        assertEquals("0", extractData.getValues("extended-properties:TotalTime")[0]);
        assertEquals("たぐ", extractData.getValues("meta:keyword")[0]);
        assertEquals("花子", extractData.getValues("extended-properties:Manager")[0]);
        assertEquals("ぶんるい", extractData.getValues("cp:category")[0]);
        assertEquals("application/vnd.ms-excel", extractData.getValues("Content-Type")[0]);

    }

    @Test
    public void test_getTika_msexcelx() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/msoffice/test.xlsx");
        final ExtractData extractData = tikaExtractor.getText(in, null);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
        for (final String key : extractData.getKeySet()) {
            logger.info("{}={}", key, String.join("|", extractData.getValues(key)));
        }
        assertEquals("こめんと", extractData.getValues("dc:description")[0]);
        assertEquals("14.0300", extractData.getValues("extended-properties:AppVersion")[0]);
        assertEquals("さぶたいとる|たぐ", String.join("|", extractData.getValues("dc:subject")));
        assertEquals("Microsoft Excel", extractData.getValues("extended-properties:Application")[0]);
        assertEquals("sugaya", extractData.getValues("meta:last-author")[0]);
        assertEquals("太郎", extractData.getValues("dc:creator")[0]);
        assertEquals("かいしゃ", extractData.getValues("extended-properties:Company")[0]);
        assertEquals("1997-01-08T22:48:59Z", extractData.getValues("dcterms:created")[0]);
        assertEquals("2012-05-18T22:50:00Z", extractData.getValues("dcterms:modified")[0]);
        assertEquals("false", extractData.getValues("msoffice:excel:protected-worksheet")[0]);
        assertEquals("じょうたい", extractData.getValues("cp:contentStatus")[0]);
        assertEquals("たいとる", extractData.getValues("dc:title")[0]);
        assertEquals("None", extractData.getValues("extended-properties:DocSecurityString")[0]);
        assertEquals("たぐ", extractData.getValues("meta:keyword")[0]);
        assertEquals("花子", extractData.getValues("extended-properties:Manager")[0]);
        assertEquals("ぶんるい", extractData.getValues("cp:category")[0]);
        assertEquals("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", extractData.getValues("Content-Type")[0]);
        assertEquals("かいしゃ", extractData.getValues("dc:publisher")[0]);
    }

    @Test
    public void test_getTika_mspowerpoint() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/msoffice/test.ppt");
        final ExtractData extractData = tikaExtractor.getText(in, null);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
        for (final String key : extractData.getKeySet()) {
            logger.info("{}={}", key, String.join("|", extractData.getValues(key)));
        }
        assertEquals("2", extractData.getValues("cp:revision")[0]);
        assertEquals("こめんと", extractData.getValues("w:Comments")[0]);
        assertEquals("1", extractData.getValues("meta:word-count")[0]);
        assertEquals("たぐ|さぶたいとる", String.join("|", extractData.getValues("dc:subject")));
        assertEquals("Microsoft PowerPoint", extractData.getValues("extended-properties:Application")[0]);
        assertEquals("sugaya", extractData.getValues("meta:last-author")[0]);
        assertEquals("太郎", extractData.getValues("dc:creator")[0]);
        assertEquals("かいしゃ", extractData.getValues("extended-properties:Company")[0]);
        assertEquals("1", extractData.getValues("meta:slide-count")[0]);
        assertEquals("1", extractData.getValues("xmpTPg:NPages")[0]);
        assertEquals("2009-06-26T21:44:55Z", extractData.getValues("dcterms:created")[0]);
        assertEquals("2012-05-18T22:46:36Z", extractData.getValues("dcterms:modified")[0]);
        assertEquals("たいとる", extractData.getValues("dc:title")[0]);
        assertEquals("1126220000", extractData.getValues("extended-properties:TotalTime")[0]);
        assertEquals("たぐ", extractData.getValues("meta:keyword")[0]);
        assertEquals("花子", extractData.getValues("extended-properties:Manager")[0]);
        assertEquals("ぶんるい", extractData.getValues("cp:category")[0]);
        assertEquals("application/vnd.ms-powerpoint", extractData.getValues("Content-Type")[0]);
    }

    @Test
    public void test_getTika_mspowerpointx() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/msoffice/test.pptx");
        final ExtractData extractData = tikaExtractor.getText(in, null);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
        for (final String key : extractData.getKeySet()) {
            logger.info("{}={}", key, String.join("|", extractData.getValues(key)));
        }
        assertEquals("2", extractData.getValues("cp:revision")[0]);
        assertEquals("こめんと", extractData.getValues("dc:description")[0]);
        assertEquals("14.0000", extractData.getValues("extended-properties:AppVersion")[0]);
        assertEquals("1", extractData.getValues("meta:paragraph-count")[0]);
        assertEquals("1", extractData.getValues("meta:word-count")[0]);
        assertEquals("さぶたいとる|たぐ", String.join("|", extractData.getValues("dc:subject")));
        assertEquals("画面に合わせる (4:3)", extractData.getValues("extended-properties:PresentationFormat")[0]);
        assertEquals("Microsoft Office PowerPoint", extractData.getValues("extended-properties:Application")[0]);
        assertEquals("sugaya", extractData.getValues("meta:last-author")[0]);
        assertEquals("太郎", extractData.getValues("dc:creator")[0]);
        assertEquals("かいしゃ", extractData.getValues("extended-properties:Company")[0]);
        assertEquals("1", extractData.getValues("meta:slide-count")[0]);
        assertEquals("1", extractData.getValues("xmpTPg:NPages")[0]);
        assertEquals("2009-06-26T21:44:55Z", extractData.getValues("dcterms:created")[0]);
        assertEquals("2012-05-18T22:47:45Z", extractData.getValues("dcterms:modified")[0]);
        assertEquals("じょうたい", extractData.getValues("cp:contentStatus")[0]);
        assertEquals("たいとる", extractData.getValues("dc:title")[0]);
        assertEquals("None", extractData.getValues("extended-properties:DocSecurityString")[0]);
        assertEquals("たぐ", extractData.getValues("meta:keyword")[0]);
        assertEquals("花子", extractData.getValues("extended-properties:Manager")[0]);
        assertEquals("ぶんるい", extractData.getValues("cp:category")[0]);
        assertEquals("application/vnd.openxmlformats-officedocument.presentationml.presentation", extractData.getValues("Content-Type")[0]);
        assertEquals("かいしゃ", extractData.getValues("dc:publisher")[0]);
    }

    @Test
    public void test_getTika_zip() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/zip/test.zip");
        final ExtractData extractData = tikaExtractor.getText(in, null);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
        assertTrue(content.contains("テキスト"));
    }

    @Test
    public void test_getTika_zip_bom() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/zip/test_size.zip");
        tikaExtractor.maxCompressionRatio = 1;
        tikaExtractor.maxUncompressionSize = 10000;
        try {
            tikaExtractor.getText(in, null);
            fail();
        } catch (final ExtractException e) {
            logger.info(e.getMessage());
            // the limit is what stops it, not another failure of the parse
            boolean zipBomb = false;
            for (Throwable t = e; t != null; t = t.getCause()) {
                zipBomb |= t.getMessage() != null && t.getMessage().contains("Suspected zip bomb");
            }
            Assertions.assertTrue(zipBomb, "no 'Suspected zip bomb' in the cause chain of " + e);
        }
    }

    // Tika wraps the zip bomb SAXException in a TikaException whose message does not mention it, and the
    // xmlExtractor fallback for SAXException must not return the raw zip bytes as text
    @Test
    public void test_getTika_zip_bomb_with_xmlExtractor() throws IOException {
        final StandardCrawlerContainer container = new StandardCrawlerContainer();
        container.singleton("mimeTypeHelper", MimeTypeHelperImpl.class)
                .singleton("tikaExtractor", TikaExtractor.class)
                .singleton("xmlExtractor", XmlExtractor.class);
        final TikaExtractor extractor = container.getComponent("tikaExtractor");

        final ByteArrayOutputStream zip = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(zip)) {
            out.putNextEntry(new ZipEntry("bomb.txt"));
            out.write("a".repeat(5000000).getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        try {
            extractor.getText(new ByteArrayInputStream(zip.toByteArray()), null);
            fail();
        } catch (final ExtractException e) {
            Assertions.assertTrue(e.getMessage().contains("reason=zipBombDetected"), e.getMessage());
        }
    }

    // a part of an OOXML file with more entity expansions than the JDK allows makes Tika throw a SAXException, and the
    // xmlExtractor fallback, which is for XML documents, must not return the raw zip bytes as the text of the document
    @Test
    public void test_getTika_ooxmlEntityBombIsNotReadAsXml() throws IOException {
        final StandardCrawlerContainer container = new StandardCrawlerContainer();
        container.singleton("mimeTypeHelper", MimeTypeHelperImpl.class)
                .singleton("tikaExtractor", TikaExtractor.class)
                .singleton("xmlExtractor", XmlExtractor.class);
        final TikaExtractor extractor = container.getComponent("tikaExtractor");

        final StringBuilder dtd = new StringBuilder("<!DOCTYPE w:document [<!ENTITY e0 \"ENTITYBOMBTEXT\">");
        for (int i = 1; i < 10; i++) {
            dtd.append("<!ENTITY e").append(i).append(" \"");
            for (int j = 0; j < 10; j++) {
                dtd.append("&e").append(i - 1).append(";");
            }
            dtd.append("\">");
        }
        dtd.append("]>");
        final String document = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" + dtd
                + "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body><w:p><w:r><w:t>&e9;</w:t></w:r></w:p></w:body></w:document>";
        final ByteArrayOutputStream docx = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(docx)) {
            out.putNextEntry(new ZipEntry("[Content_Types].xml"));
            out.write(
                    ("<?xml version=\"1.0\" encoding=\"UTF-8\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                            + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                            + "<Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/word/document.xml\" "
                            + "ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/></Types>")
                                    .getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
            out.putNextEntry(new ZipEntry("_rels/.rels"));
            out.write(
                    ("<?xml version=\"1.0\" encoding=\"UTF-8\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                            + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" "
                            + "Target=\"word/document.xml\"/></Relationships>").getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
            out.putNextEntry(new ZipEntry("word/document.xml"));
            out.write(document.getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        try {
            final String content = extractor.getText(new ByteArrayInputStream(docx.toByteArray()), null).getContent();
            Assertions.assertFalse(content.contains("[Content_Types].xml") || content.startsWith("PK"),
                    "the zip bytes are the text: " + content);
        } catch (final ExtractException e) {
            // refused: no text is better than the raw bytes of the package
            Assertions.assertFalse(e.getMessage().contains("reason=zipBombDetected"), e.getMessage());
        }
    }

    @Test
    public void test_isXmlType() {
        Assertions.assertTrue(tikaExtractor.isXmlType(null));
        Assertions.assertTrue(tikaExtractor.isXmlType("application/xml"));
        Assertions.assertTrue(tikaExtractor.isXmlType("text/xml; charset=UTF-8"));
        Assertions.assertTrue(tikaExtractor.isXmlType("application/rss+xml"));
        Assertions.assertTrue(tikaExtractor.isXmlType("application/atom+xml"));
        Assertions.assertFalse(tikaExtractor.isXmlType("application/vnd.openxmlformats-officedocument.wordprocessingml.document"));
        Assertions.assertFalse(tikaExtractor.isXmlType("application/vnd.oasis.opendocument.text"));
        Assertions.assertFalse(tikaExtractor.isXmlType("application/zip"));
    }

    @Test
    public void test_getTika_tar() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/tar/test.tar");
        final ExtractData extractData = tikaExtractor.getText(in, null);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
        assertTrue(content.contains("テキスト"));
    }

    @Test
    public void test_getTika_targz() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/gz/test.tar.gz");
        final ExtractData extractData = tikaExtractor.getText(in, null);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
        assertTrue(content.contains("テキスト"));
    }

    @Test
    public void test_getTika_gz() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/gz/test.txt.gz");
        final ExtractData extractData = tikaExtractor.getText(in, null);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("fcgziptoken"));
    }

    @Test
    public void test_getTika_zst() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/zst/test.txt.zst");
        final ExtractData extractData = tikaExtractor.getText(in, null);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("fczstdtoken"));
    }

    @Test
    public void test_getTika_tarzst() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/zst/test.tar.zst");
        final ExtractData extractData = tikaExtractor.getText(in, null);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("fcztarzstdtoken"));
    }

    @Test
    public void test_getTika_xml() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/test_utf8.xml");
        final ExtractData extractData = tikaExtractor.getText(in, null);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertEquals(extractData.getValues("dc:title")[0], "タイトル");
        assertTrue(content.contains("テスト"));
    }

    @Test
    public void test_getTika_xml_sjis() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/test_sjis.xml");
        final Map<String, String> params = new HashMap<String, String>();
        params.put("resourceName", "test_sjis.xml");
        final ExtractData extractData = tikaExtractor.getText(in, params);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
    }

    @Test
    public void test_getTika_xml_entity() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/test_entity.xml");
        final ExtractData extractData = tikaExtractor.getText(in, null);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
    }

    @Test
    public void test_getTika_xml_broken() throws UnsupportedEncodingException {
        final InputStream in = new ByteArrayInputStream("<?xml encoding=\"UTF-8\"/><hoge>テスト<br></hoge>".getBytes(Constants.UTF_8));
        final ExtractData extractData = tikaExtractor.getText(in, null);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
    }

    @Test
    public void test_getTika_java() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/program/test.java");
        final Map<String, String> params = new HashMap<String, String>();
        params.put("Content-Type", "text/plain");
        params.put("resourceName", "test.java");
        final ExtractData extractData = tikaExtractor.getText(in, params);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
    }

    @Test
    public void test_getTika_java_1() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/program/test.java");
        final Map<String, String> params = new HashMap<String, String>();
        params.put("Content-Type", "text/plain");
        final ExtractData extractData = tikaExtractor.getText(in, params);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
    }

    @Test
    public void test_getTika_java_2() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/program/test.java");
        final Map<String, String> params = new HashMap<String, String>();
        params.put("resourceName", "test.java");
        final ExtractData extractData = tikaExtractor.getText(in, params);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
    }

    @Test
    public void test_getTika_java_3() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/program/test.java");
        final ExtractData extractData = tikaExtractor.getText(in, null);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
    }

    @Test
    public void test_getTika_java_4() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/program/test.java");
        final Map<String, String> params = new HashMap<String, String>();
        params.put("Content-Type", "text/x-java-source");
        final ExtractData extractData = tikaExtractor.getText(in, params);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
    }

    @Test
    public void test_getTika_js() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/program/test.js");
        final Map<String, String> params = new HashMap<String, String>();
        params.put("Content-Type", "text/plain");
        params.put("resourceName", "test.js");
        final ExtractData extractData = tikaExtractor.getText(in, params);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
    }

    @Test
    public void test_getTika_c() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/program/test.c");
        final ExtractData extractData = tikaExtractor.getText(in, null);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
    }

    @Test
    public void test_getTika_cpp() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/program/test.cpp");
        final ExtractData extractData = tikaExtractor.getText(in, null);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
    }

    @Test
    public void test_getTika_h() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/program/test.h");
        final ExtractData extractData = tikaExtractor.getText(in, null);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
    }

    @Test
    public void test_getTika_hpp() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/program/test.hpp");
        final ExtractData extractData = tikaExtractor.getText(in, null);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
    }

    @Test
    public void test_getTika_sh() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/test.sh");
        final ExtractData extractData = tikaExtractor.getText(in, null);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
    }

    @Test
    public void test_getTika_rtf() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/test.rtf");
        final ExtractData extractData = tikaExtractor.getText(in, null);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
    }

    @Test
    public void test_getTika_gif() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/image/test.gif");
        final ExtractData extractData = tikaExtractor.getText(in, null);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("Test"));
    }

    @Test
    public void test_getTika_jpg() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/image/test.jpg");
        final ExtractData extractData = tikaExtractor.getText(in, null);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("Test"));
    }

    @Test
    public void test_getTika_png() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/image/test.png");
        final ExtractData extractData = tikaExtractor.getText(in, null);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("Test"));
    }

    @Test
    public void test_getTika_webp_skipOcr() {
        final TesseractOCRConfig config = new TesseractOCRConfig();
        config.setSkipOcr(true);
        tikaExtractor.setTesseractOCRConfig(config);
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/image/test_ocr.webp");
        final ExtractData extractData = tikaExtractor.getText(in, null);
        CloseableUtil.closeQuietly(in);
        assertEquals("image/webp", extractData.getValues(ExtractData.CONTENT_TYPE)[0]);
        assertFalse(extractData.getContent().contains("Invoice"));
    }

    // Tika 4.3 refuses a WebP image in its OCR parser, so the image is decoded before it is handed over
    @Test
    public void test_getTika_webp_ocr() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(new TesseractOCRParser().hasTesseract(), "tesseract is not installed");
        final TesseractOCRConfig config = new TesseractOCRConfig();
        config.setLanguage("eng");
        tikaExtractor.setTesseractOCRConfig(config);
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/image/test_ocr.webp");
        final ExtractData extractData = tikaExtractor.getText(in, null);
        CloseableUtil.closeQuietly(in);
        assertEquals("image/webp", extractData.getValues(ExtractData.CONTENT_TYPE)[0]);
        assertTrue(extractData.getContent().contains("Invoice 2026"));
        // the metadata is not kept twice
        for (final String key : extractData.getKeySet()) {
            Assertions.assertEquals(1, extractData.getValues(key).length, key);
        }
    }

    @Test
    public void test_getTika_null() {
        try {
            tikaExtractor.getText(null, null);
            fail();
        } catch (final CrawlerSystemException e) {
            // NOP
        }
    }

    private Map<String, String> createParams(String url, String resoureName) {
        Map<String, String> params = new HashMap<>();
        params.put(ExtractData.URL, url);
        params.put(ExtractData.RESOURCE_NAME_KEY, resoureName);
        return params;
    }

    @Test
    public void test_getPdfPassword_null() {
        String url;
        String resourceName;

        url = null;
        resourceName = null;
        assertNull(tikaExtractor.getPassword(createParams(url, resourceName)));

        url = "http://test.com/hoge1.pdf";
        resourceName = null;
        assertNull(tikaExtractor.getPassword(createParams(url, resourceName)));

        url = "http://test.com/hoge1.pdf";
        resourceName = "hoge2.pdf";
        assertNull(tikaExtractor.getPassword(createParams(url, resourceName)));

        url = null;
        resourceName = "hoge2.pdf";
        assertNull(tikaExtractor.getPassword(createParams(url, resourceName)));
    }

    @Test
    public void test_getPdfPassword() {
        String url;
        String resourceName;
        tikaExtractor.addPassword(".*hoge1.pdf", "password");
        tikaExtractor.addPassword("fuga.pdf", "PASSWORD");

        url = null;
        resourceName = null;
        assertNull(tikaExtractor.getPassword(createParams(url, resourceName)));

        url = "http://test.com/hoge1.pdf";
        resourceName = null;
        assertEquals("password", tikaExtractor.getPassword(createParams(url, resourceName)));

        url = "http://test.com/hoge1.pdf";
        resourceName = "hoge2.pdf";
        assertEquals("password", tikaExtractor.getPassword(createParams(url, resourceName)));

        url = null;
        resourceName = "hoge2.pdf";
        assertNull(tikaExtractor.getPassword(createParams(url, resourceName)));

        url = null;
        resourceName = "hoge1.pdf";
        assertEquals("password", tikaExtractor.getPassword(createParams(url, resourceName)));

        url = "http://test.com/fuga.pdf";
        resourceName = null;
        assertNull(tikaExtractor.getPassword(createParams(url, resourceName)));

        url = null;
        resourceName = "fuga.pdf";
        assertEquals("PASSWORD", tikaExtractor.getPassword(createParams(url, resourceName)));
    }

    /**
     * Verifies that running many concurrent extractions does not leave
     * {@link System#out}/{@link System#err} permanently redirected. The previous
     * implementation swapped the JVM streams without synchronization, so two
     * threads racing through the swap could lose the original references.
     */
    @Test
    public void test_concurrentExtraction_doesNotCorruptSystemStreams() throws Exception {
        final PrintStream originalOut = System.out;
        final PrintStream originalErr = System.err;

        final int threadCount = 16;
        final int iterations = 8;
        final ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        final CountDownLatch start = new CountDownLatch(1);
        final List<Throwable> failures = java.util.Collections.synchronizedList(new ArrayList<>());
        try {
            for (int i = 0; i < threadCount; i++) {
                pool.submit(() -> {
                    try {
                        start.await();
                        for (int j = 0; j < iterations; j++) {
                            final InputStream in = ResourceUtil.getResourceAsStream("extractor/test.txt");
                            try {
                                tikaExtractor.getText(in, null);
                            } finally {
                                CloseableUtil.closeQuietly(in);
                            }
                        }
                    } catch (final Throwable t) {
                        failures.add(t);
                    }
                });
            }
            start.countDown();
            pool.shutdown();
            assertTrue(pool.awaitTermination(60, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
        Assertions.assertTrue(failures.isEmpty(), "concurrent extractions threw: " + failures);
        Assertions.assertSame(originalOut, System.out, "System.out must be restored to its original reference");
        Assertions.assertSame(originalErr, System.err, "System.err must be restored to its original reference");
    }

    /**
     * Verifies that an exception thrown during extraction still restores
     * {@link System#out}/{@link System#err}.
     */
    @Test
    public void test_systemStreamsRestoredOnException() {
        final PrintStream originalOut = System.out;
        final PrintStream originalErr = System.err;
        try {
            tikaExtractor.getText(null, null);
            Assertions.fail("expected CrawlerSystemException");
        } catch (final CrawlerSystemException expected) {
            // null input always throws synchronously, before muting; this exercises
            // the simplest restore path.
        }
        Assertions.assertSame(originalOut, System.out);
        Assertions.assertSame(originalErr, System.err);

        // Also exercise the muted path: feed a non-byte stream so the muting branch
        // runs, but force the underlying stream to throw mid-read.
        final InputStream broken = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("boom");
            }
        };
        try {
            tikaExtractor.getText(broken, null);
            Assertions.fail("expected ExtractException");
        } catch (final ExtractException expected) {
            // ok
        }
        Assertions.assertSame(originalOut, System.out, "System.out must be restored after a thrown extraction");
        Assertions.assertSame(originalErr, System.err, "System.err must be restored after a thrown extraction");
    }

    /**
     * When the input is large enough for the on-disk staging file to be created, the
     * old implementation also let Tika spool the same bytes into a second temp file
     * (apache-tika-*). With the fix only the outer staging file should appear.
     */
    @Test
    public void test_dfosSpilledToDisk_noDoubleTempFile() throws Exception {
        final Path tempDir = Files.createTempDirectory("tikaExtractor-test-");
        final String originalTmp = System.getProperty("java.io.tmpdir");
        System.setProperty("java.io.tmpdir", tempDir.toAbsolutePath().toString());
        try {
            // Build an input large enough to ensure the staging file is created. The
            // payload is plain text repeated to about 4 MB.
            final byte[] chunk = "Concurrent extraction stress payload テスト 1234567890\n".getBytes(StandardCharsets.UTF_8);
            final int targetBytes = 4 * 1024 * 1024;
            final int repeats = (targetBytes / chunk.length) + 1;
            final byte[] data = new byte[chunk.length * repeats];
            for (int i = 0; i < repeats; i++) {
                System.arraycopy(chunk, 0, data, i * chunk.length, chunk.length);
            }

            // BufferedInputStream is not a ByteArrayInputStream, so the on-disk path runs.
            final InputStream in = new java.io.BufferedInputStream(new java.io.ByteArrayInputStream(data));
            final ExtractData result = tikaExtractor.getText(in, null);
            assertNotNull(result);
            CloseableUtil.closeQuietly(in);

            final List<String> tikaTempFilesSeen = new ArrayList<>();
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(tempDir)) {
                for (final Path p : stream) {
                    final String name = p.getFileName().toString();
                    if (name.startsWith("apache-tika-")) {
                        tikaTempFilesSeen.add(name);
                    }
                }
            }
            Assertions.assertTrue(tikaTempFilesSeen.isEmpty(),
                    "Tika should not have spooled a second temp file, but saw: " + tikaTempFilesSeen);
        } finally {
            if (originalTmp != null) {
                System.setProperty("java.io.tmpdir", originalTmp);
            }
            // Clean up any leftover files (deleteInBackground may still be racing).
            Thread.sleep(200);
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(tempDir)) {
                for (final Path p : stream) {
                    try {
                        Files.deleteIfExists(p);
                    } catch (final IOException ignore) {
                        // best effort
                    }
                }
            }
            Files.deleteIfExists(tempDir);
        }
    }

    /**
     * For a small {@link ByteArrayInputStream}, neither the outer staging file nor
     * Tika's internal spool should be created.
     */
    @Test
    public void test_dfosInMemory_noTempFileCreated() throws Exception {
        final Path tempDir = Files.createTempDirectory("tikaExtractor-test-");
        final String originalTmp = System.getProperty("java.io.tmpdir");
        System.setProperty("java.io.tmpdir", tempDir.toAbsolutePath().toString());
        try {
            final byte[] data = "Small inline payload テスト".getBytes(StandardCharsets.UTF_8);
            final ByteArrayInputStream in = new ByteArrayInputStream(data);
            final ExtractData result = tikaExtractor.getText(in, null);
            assertNotNull(result);
            CloseableUtil.closeQuietly(in);

            final List<String> leftover = new ArrayList<>();
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(tempDir)) {
                for (final Path p : stream) {
                    final String name = p.getFileName().toString();
                    if (name.startsWith("tikaExtractor-") || name.startsWith("apache-tika-")) {
                        leftover.add(name);
                    }
                }
            }
            Assertions.assertTrue(leftover.isEmpty(), "In-memory path must not create temp files, but saw: " + leftover);
        } finally {
            if (originalTmp != null) {
                System.setProperty("java.io.tmpdir", originalTmp);
            }
            Thread.sleep(100);
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(tempDir)) {
                for (final Path p : stream) {
                    try {
                        Files.deleteIfExists(p);
                    } catch (final IOException ignore) {
                        // best effort
                    }
                }
            }
            Files.deleteIfExists(tempDir);
        }
    }

    /**
     * Verifies that bytes written to {@link System#out}/{@link System#err} while the
     * streams are muted are not silently discarded. The previous fix swapped the
     * streams to a {@code NullOutputStream}; we now buffer them and re-emit through
     * the logger when extraction finishes so operators still see Tika parser
     * diagnostics (PDFBox font warnings, JBIG2 warnings, legacy POI debug, ...).
     */
    @Test
    public void test_systemStreamsCapturedAndReplayed() throws Exception {
        final List<String> replayedOut = java.util.Collections.synchronizedList(new ArrayList<>());
        final List<String> replayedErr = java.util.Collections.synchronizedList(new ArrayList<>());

        // Subclass that injects writes to System.out/System.err while the muting is
        // active and observes the replayed bytes through the test hook.
        final TikaExtractor spy = new TikaExtractor() {
            @Override
            protected TikaInputStream openTikaInput(final byte[] bytes, final java.io.File tempFile) throws IOException {
                System.out.println("HELLO_FROM_PARSER_OUT");
                System.err.println("HELLO_FROM_PARSER_ERR");
                return super.openTikaInput(bytes, tempFile);
            }

            @Override
            protected void onReplayCaptured(final String text, final boolean fromStderr) {
                if (fromStderr) {
                    replayedErr.add(text);
                } else {
                    replayedOut.add(text);
                }
            }
        };
        spy.init();

        final PrintStream originalOut = System.out;
        final PrintStream originalErr = System.err;

        final InputStream in = ResourceUtil.getResourceAsStream("extractor/test.txt");
        try {
            final ExtractData result = spy.getText(in, null);
            assertNotNull(result);
        } finally {
            CloseableUtil.closeQuietly(in);
        }

        // streams must be restored
        Assertions.assertSame(originalOut, System.out);
        Assertions.assertSame(originalErr, System.err);

        // captured stdout/stderr must have been replayed via the hook
        Assertions.assertFalse(replayedOut.isEmpty(), "captured stdout was not replayed");
        Assertions.assertFalse(replayedErr.isEmpty(), "captured stderr was not replayed");
        Assertions.assertTrue(String.join("\n", replayedOut).contains("HELLO_FROM_PARSER_OUT"),
                "expected captured stdout to contain the marker, got: " + replayedOut);
        Assertions.assertTrue(String.join("\n", replayedErr).contains("HELLO_FROM_PARSER_ERR"),
                "expected captured stderr to contain the marker, got: " + replayedErr);
    }

    /**
     * Locks down the encoding contract for the muted-stream capture/replay path:
     * bytes written to {@link System#out}/{@link System#err} during extraction must be
     * decoded with {@link java.nio.charset.Charset#defaultCharset()} so that the
     * replayed text is a lossless round-trip of what Tika/PDFBox/POI emitted
     * (which they emit through {@link PrintStream}s the JVM wraps with the JVM
     * default charset). A different charset here would risk character
     * substitution for diagnostics containing non-ASCII text.
     */
    @Test
    public void test_capturedSystemStreams_useDefaultCharset() throws Exception {
        final String marker = "Türkçe-日本語-✓";
        // Round-trip is only meaningful when the JVM default charset can actually
        // represent the marker. On platforms whose default is e.g. ISO-8859-1
        // (rare on Java 21+), skip rather than report a false failure.
        org.junit.jupiter.api.Assumptions.assumeTrue(java.nio.charset.Charset.defaultCharset().newEncoder().canEncode(marker),
                "skipping: JVM default charset " + java.nio.charset.Charset.defaultCharset() + " cannot represent the test marker");
        final List<String> replayedOut = java.util.Collections.synchronizedList(new ArrayList<>());

        final TikaExtractor spy = new TikaExtractor() {
            @Override
            protected TikaInputStream openTikaInput(final byte[] bytes, final java.io.File tempFile) throws IOException {
                System.out.println(marker);
                return super.openTikaInput(bytes, tempFile);
            }

            @Override
            protected void onReplayCaptured(final String text, final boolean fromStderr) {
                if (!fromStderr) {
                    replayedOut.add(text);
                }
            }
        };
        spy.init();

        final InputStream in = ResourceUtil.getResourceAsStream("extractor/test.txt");
        try {
            spy.getText(in, null);
        } finally {
            CloseableUtil.closeQuietly(in);
        }

        Assertions.assertFalse(replayedOut.isEmpty(), "captured stdout was not replayed");
        final String joined = String.join("\n", replayedOut);
        Assertions.assertTrue(joined.contains(marker),
                "replayed stdout must round-trip non-ASCII text via the JVM default charset, got: " + joined);
    }

    /**
     * Verifies that the bounded capture buffer caps at its configured size and
     * appends a truncation marker once instead of growing without bound.
     */
    @Test
    public void test_boundedCaptureBuffer_truncatesAtCapacity() throws Exception {
        final TikaExtractor.BoundedByteArrayOutputStream buf = new TikaExtractor.BoundedByteArrayOutputStream(16);
        // Write more than the cap in a single call.
        final byte[] payload = new byte[64];
        java.util.Arrays.fill(payload, (byte) 'x');
        buf.write(payload, 0, payload.length);
        // Subsequent writes are dropped.
        buf.write("MORE".getBytes(StandardCharsets.UTF_8));
        buf.write('!');

        final String text = new String(buf.toByteArray(), StandardCharsets.UTF_8);
        // 16 'x' bytes + the truncation marker; "MORE" / '!' must be discarded.
        Assertions.assertTrue(text.startsWith("xxxxxxxxxxxxxxxx"), "expected 16 bytes of payload, got: " + text);
        Assertions.assertTrue(text.contains("truncated"), "expected truncation marker, got: " + text);
        Assertions.assertFalse(text.contains("MORE"), "post-cap writes must be dropped");
        Assertions.assertFalse(text.contains("!"), "post-cap byte writes must be dropped");
    }

    /**
     * When muting is disabled, {@link System#out}/{@link System#err} must remain the
     * caller-visible streams throughout extraction.
     */
    @Test
    public void test_setMuteSystemStreams_false_doesNotMute() throws Exception {
        final PrintStream originalOut = System.out;
        final PrintStream originalErr = System.err;
        tikaExtractor.setMuteSystemStreams(false);
        try {
            final java.io.ByteArrayOutputStream capture = new java.io.ByteArrayOutputStream();
            final PrintStream tap = new PrintStream(capture, true);
            System.setOut(tap);
            System.setErr(tap);
            try {
                final PrintStream beforeOut = System.out;
                final PrintStream beforeErr = System.err;
                final InputStream in = ResourceUtil.getResourceAsStream("extractor/test.txt");
                try {
                    tikaExtractor.getText(in, null);
                } finally {
                    CloseableUtil.closeQuietly(in);
                }
                Assertions.assertSame(beforeOut, System.out, "System.out must not be swapped when muting is disabled");
                Assertions.assertSame(beforeErr, System.err, "System.err must not be swapped when muting is disabled");
            } finally {
                System.setOut(originalOut);
                System.setErr(originalErr);
            }
        } finally {
            tikaExtractor.setMuteSystemStreams(true);
        }
        Assertions.assertSame(originalOut, System.out);
        Assertions.assertSame(originalErr, System.err);
    }

    @Test
    public void test_createParseContext_tesseractOCRConfig() throws Exception {
        assertNull(tikaExtractor.createParseContext(null, null).get(TesseractOCRConfig.class));

        final TesseractOCRConfig defaultConfig = new TesseractOCRConfig();
        defaultConfig.setLanguage("jpn");
        tikaExtractor.setTesseractOCRConfig(defaultConfig);
        Assertions.assertSame(defaultConfig, tikaExtractor.createParseContext(null, null).get(TesseractOCRConfig.class));
        Assertions.assertSame(defaultConfig, tikaExtractor.createParseContext(null, new HashMap<>()).get(TesseractOCRConfig.class));

        final Map<String, String> params = new HashMap<>();
        params.put(TikaExtractor.TIKA_TESSERACT_CONFIG, "extractor/tesseract.properties");
        final TesseractOCRConfig config = tikaExtractor.createParseContext(null, params).get(TesseractOCRConfig.class);
        assertEquals("eng", config.getLanguage());
        assertTrue(config.isSkipOcr());
    }

    @Test
    public void test_init_tesseractOCRConfigComponent() {
        final StandardCrawlerContainer container = new StandardCrawlerContainer();
        container.<TesseractOCRConfig> singleton("tesseractOCRConfig", TesseractOCRConfig.class, config -> config.setSkipOcr(true))
                .singleton("mimeTypeHelper", MimeTypeHelperImpl.class)
                .singleton("tikaExtractor", TikaExtractor.class);
        final TikaExtractor extractor = container.getComponent("tikaExtractor");
        final TesseractOCRConfig config = extractor.createParseContext(null, null).get(TesseractOCRConfig.class);
        Assertions.assertSame(container.getComponent("tesseractOCRConfig"), config);
        assertTrue(config.isSkipOcr());
    }

    @Test
    public void test_getText_retrySkipsOcr() {
        final List<ParseContext> contexts = new ArrayList<>();
        final TikaExtractor extractor = new TikaExtractor() {
            @Override
            protected ParseContext createParseContext(final Parser parser, final Map<String, String> params) {
                final ParseContext context = super.createParseContext(parser, params);
                contexts.add(context);
                return context;
            }
        };
        extractor.init();
        final TesseractOCRConfig defaultConfig = new TesseractOCRConfig();
        extractor.setTesseractOCRConfig(defaultConfig);
        final Map<String, String> params = new HashMap<>();
        params.put(ExtractData.RESOURCE_NAME_KEY, "blank.txt");
        params.put(ExtractData.CONTENT_TYPE, "text/plain");
        extractor.getText(new ByteArrayInputStream(" ".getBytes(StandardCharsets.UTF_8)), params);
        assertEquals(2, contexts.size());
        Assertions.assertSame(defaultConfig, contexts.get(0).get(TesseractOCRConfig.class));
        assertTrue(contexts.get(1).get(TesseractOCRConfig.class).isSkipOcr());
    }

    // The only ASCII byte runs of this text are the CRLF of the line ends, 2 bytes each. Tika 4 alone takes this text
    // in Shift_JIS for UTF-16 (the lead bytes of all the characters are in the same column of 2 bytes).
    private static final String JAPANESE_TEXT =
            "日本語のテキストを検索システムに登録するための文章です。\r\n" + "検索エンジンはクロールした文書から文字を取り出します。\r\n" + "これはシフトジスで保存された普通のテキストファイルの例です。\r\n";

    private byte[] readResource(final String path) throws IOException {
        try (InputStream in = ResourceUtil.getResourceAsStream(path)) {
            return in.readAllBytes();
        }
    }

    /**
     * Extracts a text the way the transformers do, from an in-memory stream and from a stream that is
     * materialized into a temp file, and checks that both give the expected text.
     */
    private void assertExtracted(final String expected, final byte[] data, final String resourceName) {
        assertExtracted(expected, data, resourceName, null);
    }

    private void assertExtracted(final String expected, final byte[] data, final String resourceName, final String contentEncoding) {
        final Map<String, String> params = new HashMap<>();
        params.put(ExtractData.RESOURCE_NAME_KEY, resourceName);
        if (contentEncoding != null) {
            params.put(ExtractData.CONTENT_ENCODING, contentEncoding);
        }
        final String inMemory = tikaExtractor.getText(new ByteArrayInputStream(data), params).getContent();
        Assertions.assertTrue(inMemory.contains(expected), resourceName + " (in memory): " + inMemory);
        final String onDisk = tikaExtractor.getText(new BufferedInputStream(new ByteArrayInputStream(data)), params).getContent();
        Assertions.assertTrue(onDisk.contains(expected), resourceName + " (temp file): " + onDisk);
    }

    // Tika 4 ignores a plain "resourceName" key, and then leaves a text in a legacy charset empty
    @Test
    public void test_getText_resourceName_legacyCharsetText() throws Exception {
        final String text = JAPANESE_TEXT;
        assertExtracted("日本語のテキスト", text.getBytes("windows-31j"), "sjis.txt");
        assertExtracted("日本語のテキスト", text.getBytes("EUC-JP"), "eucjp.txt");
        final String csv = "名前,備考\n山田太郎,検索エンジンFessは日本語のテキストです\n鈴木花子,正しく取り出します\n";
        assertExtracted("山田太郎", csv.getBytes("windows-31j"), "sjis.csv");
        assertExtracted("山田太郎", csv.getBytes("EUC-JP"), "eucjp.csv");
    }

    // the crawler clients send UTF-8 as the Content-Encoding unless they are configured otherwise, whatever the charset of the file
    @Test
    public void test_getText_legacyCharsetText_utf8Hint() throws Exception {
        final String text = JAPANESE_TEXT;
        assertExtracted("日本語のテキスト", text.getBytes("windows-31j"), "sjis.txt", "UTF-8");
        assertExtracted("日本語のテキスト", text.getBytes("EUC-JP"), "eucjp.txt", "UTF-8");
        final String lf = text.replace("\r\n", "\n");
        assertExtracted("日本語のテキスト", lf.getBytes("windows-31j"), "sjis_lf.txt", "UTF-8");
        assertExtracted("日本語のテキスト", lf.getBytes("EUC-JP"), "eucjp_lf.txt", "UTF-8");
        final String russian = "Это обычный текст на русском языке для проверки поиска.\n".repeat(3);
        assertExtracted("обычный текст", russian.getBytes("windows-1251"), "ru.txt", "UTF-8");
        assertExtracted("日本語のテキスト", text.getBytes(StandardCharsets.UTF_8), "utf8.txt", "UTF-8");
    }

    // a text declared as Shift_JIS is decoded as windows-31j by Tika, and its NEC and IBM extension characters must be kept
    @Test
    public void test_getText_declaredShiftJisText_extensionCharacters() throws Exception {
        final String text = JAPANESE_TEXT + "㈱東京 ①番 髙橋 ～\r\n";
        assertExtracted("㈱東京 ①番 髙橋 ～", text.getBytes("windows-31j"), "sjis.txt", "Shift_JIS");
        assertExtracted("㈱東京 ①番 髙橋", text.getBytes("x-eucJP-Open"), "eucjp.txt", "EUC-JP");
    }

    // the declared charset is only a hint for the bytes of the source, and does not limit the characters of the extracted text
    @Test
    public void test_getText_charactersOutsideTheDeclaredCharset() throws Exception {
        final byte[] data = JAPANESE_TEXT.getBytes(StandardCharsets.UTF_8);
        for (final String contentEncoding : new String[] { "ISO-8859-1", "US-ASCII", "windows-1252", "unknown-charset" }) {
            assertExtracted("日本語のテキスト", data, "utf8.txt", contentEncoding);
        }
        final String western = "A short note: the café in Zürich serves “crème brûlée” – 5 € each.\r\n".repeat(3);
        assertExtracted("“crème brûlée” – 5 €", western.getBytes("windows-1252"), "western.txt", "ISO-8859-1");
    }

    // Tika 4 takes a Shift_JIS text for UTF-16 when the lead bytes of all the characters are in the same column
    @Test
    public void test_getText_shiftJisText_evenAsciiRuns() throws Exception {
        final String text = JAPANESE_TEXT;
        for (final String hint : new String[] { null, "UTF-8", "Shift_JIS" }) {
            assertExtracted("日本語のテキスト", text.getBytes("windows-31j"), "sjis.txt", hint);
        }
    }

    // the odd ASCII runs ("10", "3") of this text already mix the columns, and a space inserted in the middle would line them up
    @Test
    public void test_getText_shiftJisText_oddAsciiRuns() throws Exception {
        final String text = "売上は前年度と比較して大幅に増加しました。検索エンジンのためのクローラが文書から文字を取り出します。\r\n" + "本日の会議では、予算について検討しました。\r\n"
                + "お問い合わせは担当者までご連絡ください。製品の仕様は予告なく変更される場合があります。（10月3日）\r\n" + "売上は前年度と比較して大幅に増加しました。お問い合わせは担当者までご連絡ください。\r\n"
                + "検索エンジンのためのクローラが文書から文字を取り出します。本日の会議では、予算について検討しました。\r\n";
        for (final String hint : new String[] { null, "UTF-8" }) {
            assertExtracted("売上は前年度と比較して", text.getBytes("windows-31j"), "sjis.txt", hint);
        }
    }

    // The HTML encoding detector (tika-encoding-detector-html) reads the <meta charset> of the page. Without it, an HTML page
    // that declares its charset is reported as windows-1252 (the content-type charset, too) and a short text in another
    // charset than UTF-8 is decoded as that one.
    @Test
    public void test_getText_html_metaCharset_reported() {
        final ExtractData extractData = tikaExtractor.getText(ResourceUtil.getResourceAsStream("ajax/index.html"), null);
        assertEquals("UTF-8", extractData.getValues(ExtractData.CONTENT_ENCODING)[0]);
        assertEquals("text/html; charset=UTF-8", extractData.getValues(ExtractData.CONTENT_TYPE)[0]);
    }

    @Test
    public void test_getText_html_metaCharset_shortText() throws Exception {
        for (final String hint : new String[] { null, "UTF-8" }) {
            assertExtracted("Москва",
                    "<html><head><meta charset=\"windows-1251\"></head><body>Москва</body></html>".getBytes("windows-1251"), "ru.html",
                    hint);
            assertExtracted("naïve résumé",
                    "<html><head><meta charset=\"windows-1252\"></head><body>naïve résumé</body></html>".getBytes("windows-1252"),
                    "fr.html", hint);
        }
    }

    @Test
    public void test_getParser_afterInit() {
        final TikaExtractor extractor = new TikaExtractor();
        extractor.init();
        assertNotNull(extractor.getParser());
    }

    @Test
    public void test_getText_utf16BomText() throws Exception {
        final byte[] body = JAPANESE_TEXT.getBytes(StandardCharsets.UTF_16LE);
        final byte[] data = new byte[body.length + 2];
        data[0] = (byte) 0xFF;
        data[1] = (byte) 0xFE;
        System.arraycopy(body, 0, data, 2, body.length);
        assertExtracted("日本語のテキスト", data, "utf16.txt");
    }

    // a truncated OOXML file is salvaged only when the parse is announced with ParsingIntent
    @Test
    public void test_getText_truncatedOoxml() throws Exception {
        for (final String name : new String[] { "test.docx", "test.pptx" }) {
            final byte[] data = readResource("extractor/msoffice/" + name);
            assertExtracted("テスト", java.util.Arrays.copyOf(data, data.length * 6 / 10), name);
        }
    }

    @Test
    public void test_getText_noTikaInternalMetadata() {
        for (final String path : new String[] { "msoffice/test.docx", "msoffice/test.xlsx", "msoffice/test.pptx", "test.pdf",
                "test.txt" }) {
            final String name = path.substring(path.lastIndexOf('/') + 1);
            final Map<String, String> params = new HashMap<>();
            params.put(ExtractData.RESOURCE_NAME_KEY, name);
            final ExtractData extractData = tikaExtractor.getText(ResourceUtil.getResourceAsStream("extractor/" + path), params);
            for (final String key : extractData.getKeySet()) {
                Assertions.assertFalse(key.startsWith("tk:") || key.startsWith("X-TIKA:") || key.startsWith("zip:"), name + ": " + key);
            }
            Assertions.assertNotNull(extractData.getValues(ExtractData.CONTENT_TYPE), name);
            // Tika 4 writes it as tk:resource-name, and the legacy key is restored for the data stores
            assertEquals(name, extractData.getValues(ExtractData.RESOURCE_NAME_KEY)[0]);
        }
    }

    // the image parsers report the temp file the source is spooled to, unless the source is an in-memory stream
    @Test
    public void test_getText_noTempFileMetadata() {
        final Map<String, String> params = new HashMap<>();
        params.put(ExtractData.RESOURCE_NAME_KEY, "test.jpg");
        final ExtractData extractData = tikaExtractor.getText(ResourceUtil.getResourceAsStream("extractor/image/test.jpg"), params);
        assertEquals("image/jpeg", extractData.getValues(ExtractData.CONTENT_TYPE)[0]);
        assertNotNull(extractData.getValues("Image Width"));
        for (final String name : new String[] { "File Name", "File Size", "File Modified Date" }) {
            Assertions.assertNull(extractData.getValues(name), name);
        }
    }

    // test_size.zip is rejected with the default limits, so only the configured limits can let it through
    @Test
    public void test_getText_zipBombLimitsAreConfigurable() {
        tikaExtractor.maxCompressionRatio = 100000;
        tikaExtractor.maxUncompressionSize = 1000000000L;
        final String content = tikaExtractor.getText(ResourceUtil.getResourceAsStream("extractor/zip/test_size.zip"), null).getContent();
        assertTrue(content.length() > 1000000);
    }

    // A zip bomb in a zip that is itself a member of a zip is skipped by Tika as an embedded document, so the parse
    // returns the text written before the limit without an exception, and the cut has to be reported
    @Test
    public void test_getText_nestedZipBombIsReported() throws IOException {
        final byte[] inner = zip("bomb.txt", "0".repeat(3000000).getBytes(StandardCharsets.UTF_8));
        final byte[] outer = zip("inner.zip", inner);
        final List<Boolean> reported = new ArrayList<>();
        final TikaExtractor extractor = new TikaExtractor() {
            @Override
            protected boolean warnEmbeddedZipBomb(final Metadata metadata, final String resourceName) {
                final boolean warned = super.warnEmbeddedZipBomb(metadata, resourceName);
                reported.add(warned);
                return warned;
            }
        };
        extractor.crawlerContainer = tikaExtractor.crawlerContainer;
        extractor.maxCompressionRatio = 2;
        extractor.maxUncompressionSize = 1000000;
        extractor.init();

        final Map<String, String> params = new HashMap<>();
        params.put(ExtractData.RESOURCE_NAME_KEY, "nested.zip");
        final ExtractData extractData = extractor.getText(new ByteArrayInputStream(outer), params);

        // the text is cut at the threshold and Tika does not fail, which is why it has to be reported
        assertTrue(extractData.getContent().contains("inner.zip"));
        assertTrue(extractData.getContent().length() < 3000000);
        assertEquals(List.of(true), reported);
    }

    // a nested zip below the limits is not a zip bomb
    @Test
    public void test_getText_nestedZipIsNotReported() throws IOException {
        final byte[] outer = zip("inner.zip", zip("a.txt", "a small text".getBytes(StandardCharsets.UTF_8)));
        final List<Boolean> reported = new ArrayList<>();
        final TikaExtractor extractor = new TikaExtractor() {
            @Override
            protected boolean warnEmbeddedZipBomb(final Metadata metadata, final String resourceName) {
                final boolean warned = super.warnEmbeddedZipBomb(metadata, resourceName);
                reported.add(warned);
                return warned;
            }
        };
        extractor.crawlerContainer = tikaExtractor.crawlerContainer;
        extractor.init();
        assertTrue(extractor.getText(new ByteArrayInputStream(outer), null).getContent().contains("a small text"));
        assertEquals(List.of(false), reported);
    }

    private static byte[] zip(final String name, final byte[] data) throws IOException {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(out)) {
            zos.putNextEntry(new ZipEntry(name));
            zos.write(data);
            zos.closeEntry();
        }
        return out.toByteArray();
    }

    @Test
    public void test_getText_emptyStream() {
        assertEquals("", tikaExtractor.getText(new ByteArrayInputStream(new byte[0]), null).getContent());
    }

    @Test
    public void test_createParseContext_tesseractTimeoutSeconds() {
        final Map<String, String> params = new HashMap<>();
        params.put(TikaExtractor.TIKA_TESSERACT_CONFIG, "extractor/tesseract_legacy.properties");
        final TesseractOCRConfig config = tikaExtractor.createParseContext(null, params).get(TesseractOCRConfig.class);
        assertEquals("eng", config.getLanguage());
        // timeoutSeconds is in seconds, timeoutMillis in milliseconds
        assertEquals(120000L, config.getTimeoutMillis());
    }

    @Test
    public void test_createParseContext_pdfParserConfig() {
        // Tika 4 turned extractIncrementalUpdateInfo on, Fess keeps it off unless it is configured
        assertFalse(tikaExtractor.createParseContext(null, null).get(PDFParserConfig.class).isExtractIncrementalUpdateInfo());

        final Map<String, String> params = new HashMap<>();
        params.put(TikaExtractor.TIKA_PDF_CONFIG, "extractor/pdf.properties");
        final PDFParserConfig config = tikaExtractor.createParseContext(null, params).get(PDFParserConfig.class);
        assertTrue(config.isSortByPosition());
        assertFalse(config.isExtractIncrementalUpdateInfo());

        params.put(TikaExtractor.TIKA_PDF_CONFIG, "extractor/pdf_incremental.properties");
        assertTrue(tikaExtractor.createParseContext(null, params).get(PDFParserConfig.class).isExtractIncrementalUpdateInfo());
    }

    private InputStream numberedLines(final String prefix, final int count) {
        final StringBuilder buf = new StringBuilder();
        for (int i = 0; i < count; i++) {
            buf.append(prefix).append(i).append('\n');
        }
        return new ByteArrayInputStream(buf.toString().getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void test_getText_maxTextBytes_cutsTheText() {
        tikaExtractor.setMaxTextBytes(1000);
        final Map<String, String> params = new HashMap<>();
        params.put("Content-Type", "text/plain");

        final String content = tikaExtractor.getText(numberedLines("word", 5000), params).getContent();

        assertTrue(content.startsWith("word0 word1 word2"));
        final int bytes = content.getBytes(StandardCharsets.UTF_8).length;
        Assertions.assertTrue(bytes > 900, "the text is kept as far as the limit: " + bytes);
        Assertions.assertTrue(bytes <= 1000, "the text is cut at the limit: " + bytes);
    }

    @Test
    public void test_getText_maxTextBytes_countsUtf8Bytes() {
        tikaExtractor.setMaxTextBytes(3000);
        final Map<String, String> params = new HashMap<>();
        params.put("Content-Type", "text/plain");

        // 3 bytes per character in UTF-8, so the half of the number of the characters reaches the limit
        final String content = tikaExtractor.getText(numberedLines("日本語", 5000), params).getContent();

        final int bytes = content.getBytes(StandardCharsets.UTF_8).length;
        Assertions.assertTrue(bytes > 2900, "the text is kept as far as the limit: " + bytes);
        Assertions.assertTrue(bytes <= 3000, "the text is cut at the limit: " + bytes);
    }

    @Test
    public void test_getText_maxTextBytes_withinTheLimit() {
        tikaExtractor.setMaxTextBytes(1_000_000);
        final Map<String, String> params = new HashMap<>();
        params.put("Content-Type", "text/plain");

        final String content = tikaExtractor.getText(numberedLines("word", 100), params).getContent();

        assertTrue(content.contains("word99"));
    }

    @Test
    public void test_getText_maxTextBytes_disabled() {
        tikaExtractor.setMaxTextBytes(0);
        final Map<String, String> params = new HashMap<>();
        params.put("Content-Type", "text/plain");

        final String content = tikaExtractor.getText(numberedLines("word", 5000), params).getContent();

        assertTrue(content.contains("word4999"));
    }

    @Test
    public void test_Utf8LimitWriter_stopsAtTheLimit() throws IOException {
        final StringWriter out = new StringWriter();
        final TikaExtractor.Utf8LimitWriter writer = new TikaExtractor.Utf8LimitWriter(out, 5);

        writer.write("abc".toCharArray(), 0, 3);
        assertFalse(writer.isLimitReached());
        // "d" fits, "é" (2 bytes) does not
        writer.write("dé".toCharArray(), 0, 2);
        assertTrue(writer.isLimitReached());
        assertEquals("abcd", out.toString());

        // it ignores what is written afterwards, and does not stop the parser, so that Tika can still find a zip bomb
        writer.write("xyz".toCharArray(), 0, 3);
        assertEquals("abcd", out.toString());
    }

    @Test
    public void test_Utf8LimitWriter_surrogatePairSplitAcrossWrites() throws IOException {
        final StringWriter out = new StringWriter();
        final TikaExtractor.Utf8LimitWriter writer = new TikaExtractor.Utf8LimitWriter(out, 100);

        final char[] pair = Character.toChars(0x1F600);
        writer.write(new char[] { 'a', pair[0] }, 0, 2);
        writer.write(new char[] { pair[1], 'b' }, 0, 2);

        assertEquals("a" + new String(pair) + "b", out.toString());
        assertFalse(writer.isLimitReached());
    }

    @Test
    public void test_Utf8LimitWriter_surrogatePairIsNotCut() throws IOException {
        final StringWriter out = new StringWriter();
        final TikaExtractor.Utf8LimitWriter writer = new TikaExtractor.Utf8LimitWriter(out, 5);

        // 1 byte and 4 bytes fit in 5 bytes, but the next one does not
        final char[] pair = Character.toChars(0x1F600);
        writer.write(new char[] { 'a', pair[0], pair[1] }, 0, 3);
        assertFalse(writer.isLimitReached());
        writer.write(new char[] { 'b' }, 0, 1);
        assertTrue(writer.isLimitReached());

        assertEquals("a" + new String(pair), out.toString());
        assertTrue(out.toString().getBytes(StandardCharsets.UTF_8).length <= 5);
    }

    @Test
    public void test_Utf8LimitWriter_noLimit() throws IOException {
        final StringWriter out = new StringWriter();
        final TikaExtractor.Utf8LimitWriter writer = new TikaExtractor.Utf8LimitWriter(out, 0);

        writer.write("日本語".toCharArray(), 0, 3);

        assertEquals("日本語", out.toString());
        assertFalse(writer.isLimitReached());
    }

    @Test
    public void test_getText_maxTextBytes_xlsx() throws Exception {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (org.apache.poi.xssf.usermodel.XSSFWorkbook workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook()) {
            final org.apache.poi.ss.usermodel.Sheet sheet = workbook.createSheet("data");
            for (int i = 0; i < 2000; i++) {
                final org.apache.poi.ss.usermodel.Row row = sheet.createRow(i);
                row.createCell(0).setCellValue("name" + i);
                row.createCell(1).setCellValue("value" + i);
            }
            workbook.write(bytes);
        }
        tikaExtractor.setMaxTextBytes(5000);
        final Map<String, String> params = new HashMap<>();
        params.put("Content-Type", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

        final String content = tikaExtractor.getText(new ByteArrayInputStream(bytes.toByteArray()), params).getContent();

        assertTrue(content.contains("name0"));
        assertFalse(content.contains("name1999"));
        final int size = content.getBytes(StandardCharsets.UTF_8).length;
        Assertions.assertTrue(size > 4500 && size <= 5000, "the text is cut at the limit: " + size);
    }

    // the text that was written before the zip bomb check stopped the parser is kept up to maxZipBombTextLength
    @Test
    public void test_getText_zipBombKeepsTheBeginningOfTheText() throws IOException {
        final byte[] zip = zip("lines.txt", ("headword " + "repeatedword ".repeat(500_000)).getBytes(StandardCharsets.UTF_8));
        tikaExtractor.setMaxZipBombTextLength(1_000_000);

        final String content = tikaExtractor.getText(new ByteArrayInputStream(zip), null).getContent();

        Assertions.assertTrue(content.startsWith("lines.txt headword repeatedword"), content.substring(0, 50));
        Assertions.assertTrue(content.length() > 999_000 && content.length() <= 1_000_000, "length=" + content.length());
    }

    @Test
    public void test_getText_zipBombTextLength() throws IOException {
        // emojis, which are 2 chars each: one of the two lengths is in the middle of a pair
        final byte[] zip = zip("emoji.txt", "\uD83D\uDE00".repeat(2_000_000).getBytes(StandardCharsets.UTF_8));
        for (final int length : new int[] { 1000, 1001 }) {
            tikaExtractor.setMaxZipBombTextLength(length);

            final String content = tikaExtractor.getText(new ByteArrayInputStream(zip), null).getContent();

            Assertions.assertTrue(content.length() > length - 10 && content.length() <= length, "length=" + content.length());
            Assertions.assertTrue(content.codePoints().noneMatch(c -> c >= Character.MIN_SURROGATE && c <= Character.MAX_SURROGATE),
                    "a surrogate pair is cut: length=" + length);
        }
    }

    // with no text to keep, the extraction fails at once, without the retries for a blank content and without
    // reading the bytes of the source as its text
    @Test
    public void test_getText_zipBombWithoutTextToKeep() throws IOException {
        final ByteArrayOutputStream gzip = new ByteArrayOutputStream();
        try (GZIPOutputStream out = new GZIPOutputStream(gzip)) {
            out.write(" ".repeat(5_000_000).getBytes(StandardCharsets.UTF_8));
        }
        final AtomicInteger parseCount = new AtomicInteger();
        final TikaExtractor extractor = new TikaExtractor() {
            @Override
            protected TikaInputStream openTikaInput(final byte[] bytes, final java.io.File tempFile) throws IOException {
                parseCount.incrementAndGet();
                return super.openTikaInput(bytes, tempFile);
            }
        };
        extractor.crawlerContainer = tikaExtractor.crawlerContainer;
        extractor.setReadAsTextIfFailed(true);
        extractor.setMaxZipBombTextLength(1_000_000);
        extractor.init();

        try {
            extractor.getText(new ByteArrayInputStream(gzip.toByteArray()), null);
            fail();
        } catch (final ExtractException e) {
            Assertions.assertTrue(e.getMessage().contains("reason=zipBombDetected"), e.getMessage());
        }
        assertEquals(1, parseCount.get());
    }

    // the zip bomb that is cut at the top level is reported by the warning of the cut, not once more as an embedded one
    @Test
    public void test_getText_zipBombIsReportedOnce() throws IOException {
        final AtomicInteger embeddedReportCount = new AtomicInteger();
        final TikaExtractor extractor = new TikaExtractor() {
            @Override
            protected boolean warnEmbeddedZipBomb(final Metadata metadata, final String resourceName) {
                embeddedReportCount.incrementAndGet();
                return super.warnEmbeddedZipBomb(metadata, resourceName);
            }
        };
        extractor.crawlerContainer = tikaExtractor.crawlerContainer;
        extractor.setMaxZipBombTextLength(1000);
        extractor.init();

        extractor.getText(new ByteArrayInputStream(zip("a.txt", "a".repeat(5_000_000).getBytes(StandardCharsets.UTF_8))), null);

        assertEquals(0, embeddedReportCount.get());
    }

    // the text that the parser wrote is spooled to a file, which is deleted whether the beginning of it is kept or not
    @Test
    public void test_getText_zipBombTextFileIsDeleted() throws Exception {
        final byte[] zip = zip("a.txt", "a".repeat(5_000_000).getBytes(StandardCharsets.UTF_8));
        final Path tempDir = Files.createTempDirectory("tikaExtractor-test-");
        final String originalTmp = System.getProperty("java.io.tmpdir");
        System.setProperty("java.io.tmpdir", tempDir.toAbsolutePath().toString());
        try {
            // the text is larger than this, so it is spooled to a file
            tikaExtractor.setMemorySize(1000);
            Assertions.assertThrows(ExtractException.class, () -> tikaExtractor.getText(new ByteArrayInputStream(zip), null));
            tikaExtractor.setMaxZipBombTextLength(1000);
            tikaExtractor.getText(new ByteArrayInputStream(zip), null);

            // the files are deleted in background
            final java.io.FilenameFilter textFiles = (dir, name) -> name.startsWith("tika") && name.endsWith(".tmp");
            for (int i = 0; i < 100 && tempDir.toFile().list(textFiles).length > 0; i++) {
                Thread.sleep(50);
            }
            Assertions.assertArrayEquals(new String[0], tempDir.toFile().list(textFiles));
        } finally {
            System.setProperty("java.io.tmpdir", originalTmp);
            for (final java.io.File file : tempDir.toFile().listFiles()) {
                file.delete();
            }
            Files.delete(tempDir);
        }
    }

    // A zip of 3-byte characters (hiragana here; NUL bytes are no longer read as a text by Tika 4.3) is 3 bytes each in UTF-8, so its text reached maxTextBytes before Tika's
    // zip bomb check (characters against the source bytes) could find it, and the zip was indexed with the entry name
    @Test
    public void test_getText_zipBombOfMultiByteTextOverTheTextLimit() throws IOException {
        final byte[] zip = zip("kana.txt", "\u3042".repeat(4 << 20).getBytes(StandardCharsets.UTF_8));
        tikaExtractor.maxCompressionRatio = 100;
        tikaExtractor.maxUncompressionSize = 1_000_000;
        // the cut at 666,666 characters comes before the check at zip.length * 100 (about 1,020,000) characters
        tikaExtractor.setMaxTextBytes(2_000_000);
        Assertions.assertTrue(2_000_000 / 3 < zip.length * 100L, "zip=" + zip.length);

        try {
            tikaExtractor.getText(new ByteArrayInputStream(zip), null);
            fail();
        } catch (final ExtractException e) {
            Assertions.assertTrue(e.getMessage().contains("reason=zipBombDetected"), e.getMessage());
        }
    }

    // the same for a zip of text whose source is larger than maxTextBytes / maxCompressionRatio
    @Test
    public void test_getText_zipBombOfTextOverTheTextLimit() throws IOException {
        final byte[] data = new byte[10 << 20];
        Arrays.fill(data, (byte) 'a');
        final byte[] zip = zip("a.txt", data);
        tikaExtractor.maxCompressionRatio = 100;
        tikaExtractor.maxUncompressionSize = 1_000_000;
        tikaExtractor.setMaxTextBytes(800_000);
        Assertions.assertTrue(800_000 < zip.length * 100L, "zip=" + zip.length);

        try {
            tikaExtractor.getText(new ByteArrayInputStream(zip), null);
            fail();
        } catch (final ExtractException e) {
            Assertions.assertTrue(e.getMessage().contains("reason=zipBombDetected"), e.getMessage());
        }
    }

    // an ordinary text zip is indexed in full with the same limits
    @Test
    public void test_getText_textZipBelowTheRatio() throws IOException {
        final byte[] zip = zip("lines.txt", numberedLines("word", 300_000).readAllBytes());
        tikaExtractor.maxCompressionRatio = 100;
        tikaExtractor.maxUncompressionSize = 1_000_000;
        tikaExtractor.setMaxTextBytes(36_000_000);

        final String content = tikaExtractor.getText(new ByteArrayInputStream(zip), null).getContent();

        assertTrue(content.contains("word0 word1 word2"));
        assertTrue(content.contains("word299999"));
    }

    // a text zip over maxTextBytes below the ratio is cut at the limit, and is not a zip bomb
    @Test
    public void test_getText_textZipBelowTheRatioOverTheTextLimit() throws IOException {
        final byte[] zip = zip("lines.txt", numberedLines("word", 300_000).readAllBytes());
        tikaExtractor.maxCompressionRatio = 100;
        tikaExtractor.maxUncompressionSize = 1_000_000;
        tikaExtractor.setMaxTextBytes(1_000_000);

        final String content = tikaExtractor.getText(new ByteArrayInputStream(zip), null).getContent();

        assertTrue(content.contains("word0 word1 word2"));
        assertFalse(content.contains("word299999"));
        final int bytes = content.getBytes(StandardCharsets.UTF_8).length;
        Assertions.assertTrue(bytes > 900_000 && bytes <= 1_000_000, "the text is cut at the limit: " + bytes);
    }

    // RSS 2.0 does not require an item to have a link, and such an item is as much a part of the feed as any other
    @Test
    public void test_getText_rssItemWithoutLink() {
        final String content = extractFeed("<?xml version=\"1.0\" encoding=\"UTF-8\"?><rss version=\"2.0\"><channel>"
                + "<title>channelword</title><link>http://example.com/</link><description>channeltext</description>"
                + "<item><title>linklesstitle</title><description>&lt;p&gt;linkless&lt;/p&gt;text</description></item>"
                + "<item><title>linkedtitle</title><link>http://example.com/a</link><description>linkedtext</description></item>"
                + "<item><description>descriptiononly</description></item></channel></rss>", "feed.rss");

        Assertions.assertTrue(content.contains("channelword channeltext linklesstitle linklesstext linkedtitle linkedtext descriptiononly"),
                content);
    }

    @Test
    public void test_getText_atomEntryWithoutLink() {
        final String content = extractFeed("<?xml version=\"1.0\" encoding=\"UTF-8\"?><feed xmlns=\"http://www.w3.org/2005/Atom\">"
                + "<title>feedword</title><subtitle>feedtext</subtitle>"
                + "<entry><title>linklesstitle</title><summary>linklesstext</summary></entry>"
                + "<entry><title>linkedtitle</title><link href=\"http://example.com/a\"/><summary>linkedtext</summary></entry></feed>",
                "feed.atom");

        Assertions.assertTrue(content.contains("feedword feedtext linklesstitle linklesstext linkedtitle linkedtext"), content);
    }

    // The feed parser refuses a document type declaration, and the feed is then read as plain XML text, which declares and
    // resolves nothing
    @Test
    public void test_getText_rssDoctypeWithInternalEntity() {
        final String feed = doctypeFeed("<!DOCTYPE rss [<!ENTITY x \"entityvalue\">]>", "&x; entitytitle");

        for (final String resourceName : Arrays.asList("feed.rss", null)) {
            final String content = extractFeed(feed, resourceName);

            Assertions.assertTrue(content.contains("channelword http://example.com/ channeltext &x; entitytitle itemtext"), content);
            Assertions.assertFalse(content.contains("entityvalue"), content);
            Assertions.assertFalse(content.contains("]>"), content);
        }
    }

    @Test
    public void test_getText_atomDoctypeWithInternalEntity() {
        final String feed = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><!DOCTYPE feed [<!ENTITY x \"entityvalue\">]>"
                + "<feed xmlns=\"http://www.w3.org/2005/Atom\"><title>feedword</title><entry><title>&x; entrytitle</title>"
                + "<summary>entrytext</summary></entry></feed>";

        for (final String resourceName : Arrays.asList("feed.atom", null)) {
            final String content = extractFeed(feed, resourceName);

            Assertions.assertTrue(content.contains("feedword &x; entrytitle entrytext"), content);
            Assertions.assertFalse(content.contains("entityvalue"), content);
        }
    }

    // an external entity could read a file of the crawler
    @Test
    public void test_getText_rssDoctypeDoesNotReadFile() throws IOException {
        final Path secret = Files.createTempFile("feed-entity", ".txt");
        secret.toFile().deleteOnExit();
        Files.writeString(secret, "secretword");
        final String feed = doctypeFeed("<!DOCTYPE rss [<!ENTITY x SYSTEM \"" + secret.toUri() + "\">]>", "&x; entitytitle");

        for (final String resourceName : Arrays.asList("feed.rss", null)) {
            final String content = extractFeed(feed, resourceName);

            Assertions.assertTrue(content.contains("entitytitle itemtext"), content);
            Assertions.assertFalse(content.contains("secretword"), content);
        }
    }

    // an external entity or an external subset could make the crawler send requests
    @Test
    public void test_getText_rssDoctypeSendsNoRequest() throws IOException {
        final List<String> requests = new CopyOnWriteArrayList<>();
        final HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            requests.add(exchange.getRequestURI().getPath());
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        server.start();
        try {
            final String url = "http://" + server.getAddress().getAddress().getHostAddress() + ":" + server.getAddress().getPort();
            for (final String doctype : List.of("<!DOCTYPE rss [<!ENTITY x SYSTEM \"" + url + "/general\">]>",
                    "<!DOCTYPE rss [<!ENTITY % p SYSTEM \"" + url + "/parameter\"> %p;]>",
                    "<!DOCTYPE rss SYSTEM \"" + url + "/system.dtd\">",
                    "<!DOCTYPE rss PUBLIC \"-//Netscape Communications//DTD RSS 0.91//EN\" \"" + url + "/public.dtd\">")) {
                final String reference = doctype.contains("ENTITY x") ? "&x; entitytitle" : "entitytitle";
                for (final String resourceName : Arrays.asList("feed.rss", null)) {
                    final String content = extractFeed(doctypeFeed(doctype, reference), resourceName);

                    Assertions.assertTrue(content.contains("entitytitle itemtext"), content);
                }
            }
        } finally {
            server.stop(0);
        }

        Assertions.assertEquals(List.of(), requests);
    }

    // nested entities ("billion laughs") and a long entity that is referenced many times are not expanded
    @Test
    public void test_getText_rssDoctypeEntitiesAreNotExpanded() {
        final StringBuilder doctype = new StringBuilder("<!DOCTYPE rss [<!ENTITY a0 \"laugh\">");
        for (int i = 1; i <= 12; i++) {
            doctype.append("<!ENTITY a").append(i).append(" \"").append(("&a" + (i - 1) + ";").repeat(10)).append("\">");
        }
        doctype.append("<!ENTITY big \"").append("laugh".repeat(10_000)).append("\">]>");
        final String feed = doctypeFeed(doctype.toString(), "&a12; " + "&big;".repeat(10_000) + " entitytitle");

        final String content = Assertions.assertTimeoutPreemptively(Duration.ofSeconds(30), () -> extractFeed(feed, "feed.rss"));

        Assertions.assertTrue(content.contains("entitytitle itemtext"), content);
        Assertions.assertTrue(content.length() < feed.length(), "length: " + content.length());
        Assertions.assertFalse(content.contains("laugh"), "an entity is expanded");
    }

    // an entity of HTML is not defined in XML, so the feed parser refuses the document
    @Test
    public void test_getText_malformedFeed() {
        final String content = extractFeed(doctypeFeed("", "html&nbsp;entity"), "feed.rss");

        Assertions.assertTrue(content.contains("channeltext html\u00a0entity itemtext"), content);
    }

    private String doctypeFeed(final String doctype, final String itemTitle) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" + doctype + "<rss version=\"2.0\"><channel><title>channelword</title>"
                + "<link>http://example.com/</link><description>channeltext</description><item><title>" + itemTitle
                + "</title><description>itemtext</description></item></channel></rss>";
    }

    private String extractFeed(final String feed, final String resourceName) {
        final StandardCrawlerContainer container = new StandardCrawlerContainer();
        container.singleton("mimeTypeHelper", MimeTypeHelperImpl.class)
                .singleton("tikaExtractor", TikaExtractor.class)
                .singleton("xmlExtractor", XmlExtractor.class);
        final TikaExtractor extractor = container.getComponent("tikaExtractor");
        final Map<String, String> params = new HashMap<>();
        if (resourceName != null) {
            params.put(ExtractData.RESOURCE_NAME_KEY, resourceName);
        }
        return extractor.getText(new ByteArrayInputStream(feed.getBytes(StandardCharsets.UTF_8)), params)
                .getContent()
                .replaceAll("[ \\t\\r\\n]+", " ");
    }

    // Tika drops the text that precedes the first paragraph control word of a document without a font table
    @Test
    public void test_getText_rtfWithoutFontTable() {
        final String content = extractRtf("{\\rtf1\\ansi\\deff0 RTFNOFONT \\u26085?\\u26412?\\par}").getContent();

        Assertions.assertTrue(content.contains("RTFNOFONT 日本"), content);
    }

    @Test
    public void test_getText_rtfWithoutFontTableAndParagraph() {
        final String content = extractRtf("{\\rtf1\\ansi \\u9736?\\u9793?}").getContent();

        Assertions.assertTrue(content.contains("☈♁"), content);
    }

    @Test
    public void test_getText_rtfWithoutFontTableWithAGroupInTheText() {
        final String content = extractRtf("{\\rtf1\\ansi before {\\b bold} after\\par}").getContent();

        Assertions.assertTrue(content.contains("before bold after"), content);
    }

    @Test
    public void test_getText_rtfWithoutFontTableStartingWithHexEscape() {
        final String content = extractRtf("{\\rtf1\\ansi{\\*\\generator Gen;}\\'e9t\\'e9\\par}").getContent();

        Assertions.assertTrue(content.contains("été"), content);
        Assertions.assertFalse(content.contains("Gen"), content);
    }

    @Test
    public void test_getText_rtfWithoutFontTableKeepsTheInformationGroup() {
        final ExtractData extractData = extractRtf("{\\rtf1\\ansi{\\info{\\title RtfTitle}}{\\colortbl;}\\{braces\\} Body\\par}");

        Assertions.assertTrue(extractData.getContent().contains("{braces} Body"), extractData.getContent());
        Assertions.assertFalse(extractData.getContent().contains("RtfTitle"), extractData.getContent());
        assertEquals("RtfTitle", extractData.getValues("dc:title")[0].trim());
    }

    // a document with a font table, or one whose header ends before any text, reaches Tika byte for byte
    @Test
    public void test_rtfParserLeavesOtherDocumentsUnchanged() throws IOException {
        for (final String rtf : List.of("{\\rtf1\\ansi{\\fonttbl{\\f0\\fswiss Arial;}}\\f0\\fs20 \\u9736? text\\par}",
                "{\\rtf1\\ansi{\\colortbl;\\red0\\green0\\blue0;}\r\n\\pard text\\par}", "{\\rtf1{\\pict\\bin4 }}{{}text}",
                "{\\rtf1\\ansi{\\*\\x \\{ \\} text}}", "not RTF \\", "")) {
            assertEquals(rtf, endHeaderBeforeText(rtf));
        }
    }

    @Test
    public void test_rtfParserEndsTheHeaderBeforeTheFirstText() throws IOException {
        assertEquals("{\\rtf1\\ansi\\deff0 \\pard Text}", endHeaderBeforeText("{\\rtf1\\ansi\\deff0 Text}"));
        assertEquals("{\\rtf1\\uc1\\pard \\u-30050?}", endHeaderBeforeText("{\\rtf1\\uc1\\u-30050?}"));
        assertEquals("{\\rtf1{\\info{\\title \\} t}}\\pard \\'e9}", endHeaderBeforeText("{\\rtf1{\\info{\\title \\} t}}\\'e9}"));
    }

    @Test
    public void test_rtfParserPassesTheRestOfALongDocument() throws IOException {
        final String rtf = "{\\rtf1 " + "word ".repeat(30_000) + "}";

        assertEquals("{\\rtf1 \\pard " + rtf.substring(7), endHeaderBeforeText(rtf));
    }

    private String endHeaderBeforeText(final String rtf) throws IOException {
        try (InputStream in = NoFontTableRtfParser.endHeaderBeforeText(new ByteArrayInputStream(rtf.getBytes(StandardCharsets.US_ASCII)))) {
            return new String(in.readAllBytes(), StandardCharsets.US_ASCII);
        }
    }

    private ExtractData extractRtf(final String rtf) {
        final Map<String, String> params = new HashMap<>();
        params.put(ExtractData.RESOURCE_NAME_KEY, "test.rtf");
        return tikaExtractor.getText(new ByteArrayInputStream(rtf.getBytes(StandardCharsets.US_ASCII)), params);
    }

    @Test
    public void test_getText_missingTesseractConfig() {
        final Map<String, String> params = new HashMap<>();
        params.put(TikaExtractor.TIKA_TESSERACT_CONFIG, "extractor/no_such_tesseract.properties");
        final InputStream in = new ByteArrayInputStream("plain text body".getBytes(StandardCharsets.UTF_8));

        assertEquals("plain text body", tikaExtractor.getText(in, params).getContent());
    }

    @Test
    public void test_getText_missingPdfConfig() {
        final Map<String, String> params = new HashMap<>();
        params.put(TikaExtractor.TIKA_PDF_CONFIG, "extractor/no_such_pdf.properties");
        final InputStream in = new ByteArrayInputStream("plain text body".getBytes(StandardCharsets.UTF_8));

        assertEquals("plain text body", tikaExtractor.getText(in, params).getContent());
    }

    @Test
    public void test_getText_invalidTesseractConfigValue() {
        final Map<String, String> params = new HashMap<>();
        params.put(TikaExtractor.TIKA_TESSERACT_CONFIG, "extractor/tesseract_invalid.properties");
        final InputStream in = new ByteArrayInputStream("plain text body".getBytes(StandardCharsets.UTF_8));

        assertEquals("plain text body", tikaExtractor.getText(in, params).getContent());
    }

    @Test
    public void test_createParseContext_unreadableConfigIsLoadedOnce() {
        final List<String> loadedPaths = new ArrayList<>();
        final TikaExtractor extractor = new TikaExtractor() {
            @Override
            protected void copyConfig(final String path, final Object config) {
                loadedPaths.add(path);
                super.copyConfig(path, config);
            }
        };
        final Map<String, String> params = new HashMap<>();
        params.put(TikaExtractor.TIKA_TESSERACT_CONFIG, "extractor/no_such_tesseract.properties");
        params.put(TikaExtractor.TIKA_PDF_CONFIG, "extractor/no_such_pdf.properties");

        extractor.createParseContext(tikaExtractor.parser, params);
        extractor.createParseContext(tikaExtractor.parser, params);

        Assertions.assertEquals(List.of("extractor/no_such_tesseract.properties", "extractor/no_such_pdf.properties"), loadedPaths);
    }

    @Test
    public void test_createParseContext_unreadableConfigKeepsDefault() {
        final TesseractOCRConfig defaultConfig = new TesseractOCRConfig();
        tikaExtractor.setTesseractOCRConfig(defaultConfig);
        final Map<String, String> params = new HashMap<>();
        params.put(TikaExtractor.TIKA_TESSERACT_CONFIG, "extractor/no_such_tesseract.properties");
        params.put(TikaExtractor.TIKA_PDF_CONFIG, "extractor/no_such_pdf.properties");

        final ParseContext parseContext = tikaExtractor.createParseContext(tikaExtractor.parser, params);

        Assertions.assertSame(defaultConfig, parseContext.get(TesseractOCRConfig.class));
        Assertions.assertFalse(parseContext.get(PDFParserConfig.class).isExtractIncrementalUpdateInfo());
    }

    @Test
    public void test_getText_odtHeadingWithoutWhitespace() throws IOException {
        // content.xml is written on a single line, as many ODF producers do
        final byte[] odt = createOdt("<text:h text:outline-level=\"1\">HeadingOne</text:h><text:p>ParagraphOne</text:p>"
                + "<text:h text:outline-level=\"2\">HeadingTwo</text:h><text:p>ParagraphTwo</text:p>");

        final String content = tikaExtractor.getText(new ByteArrayInputStream(odt), null).getContent();

        Assertions.assertTrue(content.contains("HeadingOne ParagraphOne HeadingTwo ParagraphTwo"), content);
    }

    private static byte[] createOdt(final String body) throws IOException {
        final byte[] mimeType = "application/vnd.oasis.opendocument.text".getBytes(StandardCharsets.US_ASCII);
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes)) {
            final ZipEntry mimeTypeEntry = new ZipEntry("mimetype");
            mimeTypeEntry.setMethod(ZipEntry.STORED);
            mimeTypeEntry.setSize(mimeType.length);
            final CRC32 crc = new CRC32();
            crc.update(mimeType);
            mimeTypeEntry.setCrc(crc.getValue());
            out.putNextEntry(mimeTypeEntry);
            out.write(mimeType);
            out.closeEntry();
            out.putNextEntry(new ZipEntry("content.xml"));
            out.write(("<?xml version=\"1.0\" encoding=\"UTF-8\"?><office:document-content"
                    + " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
                    + " xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\" office:version=\"1.2\">"
                    + "<office:body><office:text>" + body + "</office:text></office:body></office:document-content>")
                            .getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        return bytes.toByteArray();
    }
}
