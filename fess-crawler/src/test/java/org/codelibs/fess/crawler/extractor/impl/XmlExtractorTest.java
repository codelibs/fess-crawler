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

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.codelibs.core.io.CloseableUtil;
import org.codelibs.core.io.ResourceUtil;
import org.codelibs.fess.crawler.container.StandardCrawlerContainer;
import org.codelibs.fess.crawler.entity.ExtractData;
import org.codelibs.fess.crawler.exception.CrawlerSystemException;
import org.dbflute.utflute.core.PlainTestCase;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;

/**
 * @author shinsuke
 *
 */
public class XmlExtractorTest extends PlainTestCase {
    private static final Logger logger = LogManager.getLogger(XmlExtractorTest.class);

    public XmlExtractor xmlExtractor;

    @Override
    protected void setUp(final TestInfo testInfo) throws Exception {
        super.setUp(testInfo);
        StandardCrawlerContainer container = new StandardCrawlerContainer().singleton("xmlExtractor", XmlExtractor.class);
        xmlExtractor = container.getComponent("xmlExtractor");
    }

    @Test
    public void test_getXml_utf8() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/test_utf8.xml");
        final String content = xmlExtractor.getText(in, null).getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
        assertTrue(content.contains("コメント"));
    }

    @Test
    public void test_getXml_utf8_ignoreCommentTag() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/test_utf8.xml");
        xmlExtractor.setIgnoreCommentTag(true);
        final String content = xmlExtractor.getText(in, null).getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
        assertFalse(content.contains("コメント"));
        xmlExtractor.setIgnoreCommentTag(false);
    }

    // a "<!--" that no "-->" closes does not start a comment, and many of them must not make the removal of comments slow
    @Test
    public void test_getXml_ignoreCommentTag_manyUnclosedComments() {
        xmlExtractor.setIgnoreCommentTag(true);
        // the '>' at the end makes all of it a single tag, so the time spent is that of the removal of comments
        final String unclosed = "<!-- ".repeat(200_000) + ">";

        final String content = Assertions.assertTimeoutPreemptively(Duration.ofSeconds(10),
                () -> extract("<!-- one --><r><a>alphaword</a></r><!-- two -->" + unclosed));

        assertEquals("alphaword", content);
    }

    @Test
    public void test_getXml_sjis() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/test_sjis.xml");
        final String content = xmlExtractor.getText(in, null).getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
    }

    @Test
    public void test_getXml_entity() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/test_entity.xml");
        final String content = xmlExtractor.getText(in, null).getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
    }

    @Test
    public void test_getXml_mm() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/test.mm");
        final String content = xmlExtractor.getText(in, null).getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
    }

    @Test
    public void test_getXml_empty() {
        final InputStream in = new ByteArrayInputStream("".getBytes());
        final String content = xmlExtractor.getText(in, null).getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertEquals("", content);
    }

    // a document that declares Shift_JIS is written with the NEC and IBM extension characters, which only windows-31j has
    @Test
    public void test_getXml_declaredShiftJis_extensionCharacters() throws Exception {
        final String xml = "<?xml version=\"1.0\" encoding=\"Shift_JIS\"?><doc><title>①㈱ 納品書 ㈲日本電気 髙橋﨑山</title></doc>";
        final String content = xmlExtractor.getText(new ByteArrayInputStream(xml.getBytes("windows-31j")), null).getContent();
        assertTrue(content.contains("①㈱ 納品書 ㈲日本電気 髙橋﨑山"));
    }

    @Test
    public void test_getEncoding_utf8() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/test_utf8.xml");
        final BufferedInputStream bis = new BufferedInputStream(in);
        final String encoding = xmlExtractor.getEncoding(bis);
        CloseableUtil.closeQuietly(bis);
        assertEquals("UTF-8", encoding);
    }

    @Test
    public void test_getEncoding_sjis() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/test_sjis.xml");
        final BufferedInputStream bis = new BufferedInputStream(in);
        final String encoding = xmlExtractor.getEncoding(bis);
        CloseableUtil.closeQuietly(bis);
        assertEquals("Shift_JIS", encoding);
    }

    @Test
    public void test_getEncoding_utf8bom() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/xml/test_utf8bom.xml");
        final BufferedInputStream bis = new BufferedInputStream(in);
        final String encoding = xmlExtractor.getEncoding(bis);
        CloseableUtil.closeQuietly(bis);
        assertEquals("UTF-8", encoding);
    }

    @Test
    public void test_getEncoding_utf16lebom() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/xml/test_utf16lebom.xml");
        final BufferedInputStream bis = new BufferedInputStream(in);
        final String encoding = xmlExtractor.getEncoding(bis);
        CloseableUtil.closeQuietly(bis);
        assertEquals("UTF-16LE", encoding);
    }

    @Test
    public void test_getEncoding_utf16bebom() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/xml/test_utf16bebom.xml");
        final BufferedInputStream bis = new BufferedInputStream(in);
        final String encoding = xmlExtractor.getEncoding(bis);
        CloseableUtil.closeQuietly(bis);
        assertEquals("UTF-16BE", encoding);
    }

    @Test
    public void test_getEncoding_none() {
        final InputStream in = new ByteArrayInputStream("<hoge></hoge>".getBytes());
        final BufferedInputStream bis = new BufferedInputStream(in);
        final String encoding = xmlExtractor.getEncoding(bis);
        CloseableUtil.closeQuietly(bis);
        assertEquals("UTF-8", encoding);
    }

    @Test
    public void test_getRdf() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/test.rdf");
        final String content = xmlExtractor.getText(in, null).getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
        assertTrue(content.contains("コメント"));
    }

    @Test
    public void test_getXml_null() {
        try {
            xmlExtractor.getText(null, null);
            fail();
        } catch (final CrawlerSystemException e) {
            // NOP
        }
    }

    @Test
    public void test_extractsXmlWithUtf8Bom() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/xml/test_utf8bom.xml");
        final String content = xmlExtractor.getText(in, null).getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        // The first character of the extracted text should not be a BOM (﻿) since
        // the BOM bytes are now stripped before decoding.
        assertFalse(content.startsWith("﻿"));
        assertTrue(content.length() >= 0);
        assertTrue(content.contains("鈴木太郎"));
        // A namespace declaration is markup, not text.
        assertFalse(content.contains("http://www.example.com/hoge"));
    }

    @Test
    public void test_extractsXmlWithUtf16LeBom() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/xml/test_utf16lebom.xml");
        final String content = xmlExtractor.getText(in, null).getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertFalse(content.startsWith("﻿"));
        assertTrue(content.length() >= 0);
        assertTrue(content.contains("鈴木太郎"));
        // A namespace declaration is markup, not text.
        assertFalse(content.contains("http://www.example.com/hoge"));
    }

    @Test
    public void test_extractsXmlWithUtf16BeBom() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/xml/test_utf16bebom.xml");
        final String content = xmlExtractor.getText(in, null).getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertFalse(content.startsWith("﻿"));
        assertTrue(content.length() >= 0);
        assertTrue(content.contains("鈴木太郎"));
        // A namespace declaration is markup, not text.
        assertFalse(content.contains("http://www.example.com/hoge"));
    }

    @Test
    public void test_truncatesAtMaxTextLength() {
        // Build a long XML string and verify the extractor honours maxTextLength.
        final StringBuilder sb = new StringBuilder();
        sb.append("<root>");
        for (int i = 0; i < 1000; i++) {
            sb.append("<item>x</item>");
        }
        sb.append("</root>");
        final byte[] bytes = sb.toString().getBytes(StandardCharsets.UTF_8);
        xmlExtractor.setMaxTextLength(50);
        final InputStream in = new ByteArrayInputStream(bytes);
        final ExtractData extractData = xmlExtractor.getText(in, null);
        CloseableUtil.closeQuietly(in);
        final String content = extractData.getContent();
        assertNotNull(content);
        assertTrue(content.length() <= 50);
        assertTrue(content.contains("x"));
    }

    @Test
    public void test_largeXml_streamsCorrectly() {
        // 100,000 items — verify that streaming doesn't OOM and produces correct output.
        final StringBuilder sb = new StringBuilder();
        sb.append("<root>");
        for (int i = 0; i < 100_000; i++) {
            sb.append("<item>x</item>");
        }
        sb.append("</root>");
        final byte[] bytes = sb.toString().getBytes(StandardCharsets.UTF_8);
        final InputStream in = new ByteArrayInputStream(bytes);
        final String content = xmlExtractor.getText(in, null).getContent();
        CloseableUtil.closeQuietly(in);
        assertNotNull(content);
        assertTrue(content.contains("x"));
    }

    @Test
    public void test_maxTextLength_zero_isUnlimited() {
        // maxTextLength=0 should be treated as unlimited (condition: maxTextLength > 0 is false).
        xmlExtractor.setMaxTextLength(0);
        final String xml = "<root><item>hello world</item></root>";
        final InputStream in = new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8));
        final String content = xmlExtractor.getText(in, null).getContent();
        CloseableUtil.closeQuietly(in);
        assertTrue(content.contains("hello world"));
    }

    @Test
    public void test_truncatedMetadataFlag() {
        // When truncation occurs the ExtractData must carry truncated=true and maxTextLength metadata.
        xmlExtractor.setMaxTextLength(20);
        final StringBuilder sb = new StringBuilder("<root>");
        for (int i = 0; i < 100; i++) {
            sb.append("<item>x</item>");
        }
        sb.append("</root>");
        final InputStream in = new ByteArrayInputStream(sb.toString().getBytes(StandardCharsets.UTF_8));
        final ExtractData extractData = xmlExtractor.getText(in, null);
        CloseableUtil.closeQuietly(in);
        final String[] truncated = extractData.getValues("truncated");
        assertNotNull(truncated);
        assertEquals("true", truncated[0]);
        final String[] maxLen = extractData.getValues("maxTextLength");
        assertNotNull(maxLen);
        assertEquals("20", maxLen[0]);
    }

    @Test
    public void test_getXml_adjacentElements_areSeparated() {
        assertEquals("alphaword betaword", extract("<r><a>alphaword</a><b>betaword</b></r>"));
    }

    @Test
    public void test_getXml_singleElementsInText_doNotSplitWords() {
        assertEquals("重要事項と注意点", extract("<p><strong>重要</strong>事項と<em>注意</em>点</p>"));
    }

    // XML does not tell an inline element from any other one, so adjacent elements are separated even within a word
    @Test
    public void test_getXml_adjacentInlineElements_areSeparated() {
        assertEquals("東 京", extract("<p><span>東</span><span>京</span></p>"));
    }

    @Test
    public void test_getXml_emptyElementBeforeAnElement_separates() {
        assertEquals("alphaword betaword", extract("<r>alphaword<sep/><b>betaword</b></r>"));
    }

    @Test
    public void test_getXml_declarationAndProcessingInstructions_areNotContent() {
        assertEquals("body", extract(
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" + "<?xml-stylesheet type=\"text/xsl\" href=\"style.xsl\"?><r>body</r>"));
    }

    @Test
    public void test_getXml_namespaceDeclarations_areNotContent() {
        assertEquals("A1 body",
                extract("<h:r xmlns=\"http://www.example.com/default\"\n\txmlns:h=\"http://www.example.com/hoge\"\n"
                        + "\txmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\"\n"
                        + "\txsi:schemaLocation=\"http://www.example.com/hoge hoge.xsd\" h:id=\"A1\">body</h:r>"));
        assertEquals("body", extract("<r xsi:noNamespaceSchemaLocation=\"hoge.xsd\">body</r>"));
    }

    @Test
    public void test_getXml_attributeValues_areContent() {
        assertEquals("node text child text",
                extract("<map version=\"\"><node TEXT=\"node text\"><node TEXT=\"child text\"/></node></map>"));
    }

    @Test
    public void test_getXml_cdata_isContent() {
        assertEquals("plainword markedup word", extract("<r><a><![CDATA[plainword]]></a><b><![CDATA[<p>markedup</p> word]]></b></r>"));
    }

    // a '<' that no '>' follows does not start a tag, and many of them must not make the extraction slow
    @Test
    public void test_getXml_manyUnclosedTags() {
        final String unclosed = "<".repeat(200_000);

        final String content =
                Assertions.assertTimeoutPreemptively(Duration.ofSeconds(10), () -> extract("<r><a>alphaword</a></r>" + unclosed));

        assertEquals("alphaword " + unclosed, content);
    }

    @Test
    public void test_getXml_unclosedTag_isContent() {
        assertEquals("<r alphaword", extract("<r alphaword"));
        assertEquals("alphaword <b betaword", extract("<r>alphaword</r> <b betaword"));
        assertEquals("alphaword <> betaword <<", extract("<r>alphaword <> <<x> betaword</r> <<"));
    }

    // the current output for a '>' within markup, kept so that a change of the tag search cannot alter it unnoticed; the
    // markup left over from the attribute is not an intended result
    @Test
    public void test_getXml_greaterThanInMarkup() {
        assertEquals("y\">body", extract("<r a=\"x>y\">body</r>"));
        assertEquals("note > text body", extract("<r><!-- note > text --><a>body</a></r>"));
        assertEquals("1 > 0 body", extract("<r><a><![CDATA[1 > 0]]></a><b>body</b></r>"));
    }

    // the declarations of an internal subset would be read as tags, which left the closing "]>" in the content
    @Test
    public void test_getXml_doctypeInternalSubset_isNotContent() {
        assertEquals("c textword &x; a]>b", extract("<?xml version=\"1.0\"?>\n<!-- c -->\n<!DOCTYPE r [\n<!ELEMENT r (#PCDATA)>\n"
                + "<!ENTITY x \"entityvalue\">\n] >\n<r>textword &x; a]>b</r>"));
    }

    // a "]>" in a literal, a comment or a processing instruction does not end the subset, and neither does a quotation
    // mark that is written as a character reference end a literal
    @Test
    public void test_getXml_doctypeInternalSubset_delimitersInLiteralsAndComments() {
        assertEquals("textword",
                extract("<!DOCTYPE r SYSTEM \"r[1]>.dtd\" [<!-- it's ]> --><?pi ]> \" ?><!ENTITY a \"]>\"><!ENTITY b '\"]>'>"
                        + "<!ENTITY c \"&#34;]>\"><!ENTITY d '&#39;]>'><!ENTITY e \"&quot;]&gt;\"><!ENTITY % p \"\"> %p;]>"
                        + "<r>textword</r>"));
    }

    // content is only removed when an internal subset of the prolog is read to its end
    @Test
    public void test_getXml_doctypeWithoutCompleteInternalSubset_keepsText() {
        final String body = "<r><![CDATA[titleword]]> a]>b</r>";
        assertEquals("titleword a]>b", extract("<!DOCTYPE r SYSTEM \"r[1].dtd\">" + body));
        assertEquals("titleword a]>b", extract("<!DOCTYPE r>" + body));
        assertEquals("titleword a]>b", extract("<!DOCTYPE r [ <!ELEMENT r ANY>" + body));
        assertEquals("titleword a]>b", extract("<!DOCTYPE r [ " + body));
        assertEquals("titleword a]>b", extract("<!-- <!DOCTYPE x [ -->" + body));
        assertEquals("word titleword a]>b", extract("<r><![CDATA[<!DOCTYPE x [ ]> word]]></r>" + body));
    }

    @Test
    public void test_getXml_doctypeInternalSubset_large() {
        final String xml = "<!---->".repeat(100_000) + "<!DOCTYPE r [" + "<!ENTITY x \"]>\"><!-- ]> -->".repeat(100_000)
                + " ".repeat(200_000) + "]" + " ".repeat(200_000) + "><r>textword</r>";

        assertEquals("textword", Assertions.assertTimeoutPreemptively(Duration.ofSeconds(10), () -> extract(xml)));
    }

    private String extract(final String xml) {
        return xmlExtractor.getText(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)), null).getContent();
    }
}
