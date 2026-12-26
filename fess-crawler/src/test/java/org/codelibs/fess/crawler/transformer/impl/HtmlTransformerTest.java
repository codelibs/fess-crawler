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
package org.codelibs.fess.crawler.transformer.impl;

import java.io.StringReader;
import java.net.URL;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.codelibs.fess.crawler.Constants;
import org.codelibs.fess.crawler.builder.RequestDataBuilder;
import org.codelibs.fess.crawler.entity.AccessResultDataImpl;
import org.codelibs.fess.crawler.entity.RequestData;
import org.codelibs.fess.crawler.entity.ResponseData;
import org.codelibs.fess.crawler.entity.ResultData;
import org.codelibs.fess.crawler.exception.CrawlerSystemException;
import org.codelibs.fess.crawler.extractor.impl.TikaExtractor;
import org.codelibs.nekohtml.parsers.DOMParser;
import org.dbflute.utflute.core.PlainTestCase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.w3c.dom.Document;
import org.xml.sax.InputSource;

/**
 * @author shinsuke
 *
 */
public class HtmlTransformerTest extends PlainTestCase {
    public HtmlTransformer htmlTransformer;

    @Override
    protected void setUp(final TestInfo testInfo) throws Exception {
        super.setUp(testInfo);
        htmlTransformer = new HtmlTransformer();
        htmlTransformer.setName("htmlTransformer");
        Map<String, String> featureMap = newHashMap();
        featureMap.put("http://xml.org/sax/features/namespaces", "false");
        htmlTransformer.setFeatureMap(featureMap);
        Map<String, String> propertyMap = newHashMap();
        htmlTransformer.setPropertyMap(propertyMap);
        Map<String, String> childUrlRuleMap = newHashMap();
        childUrlRuleMap.put("//A", "href");
        childUrlRuleMap.put("//AREA", "href");
        childUrlRuleMap.put("//FRAME", "src");
        childUrlRuleMap.put("//IFRAME", "src");
        childUrlRuleMap.put("//IMG", "src");
        childUrlRuleMap.put("//LINK", "href");
        childUrlRuleMap.put("//SCRIPT", "src");
        htmlTransformer.setChildUrlRuleMap(childUrlRuleMap);
    }

    @Test
    public void test_name() {
        assertEquals("htmlTransformer", htmlTransformer.getName());
    }

    @Test
    public void test_transform() {
        final byte[] data = new String("xyz").getBytes();
        final ResponseData responseData = new ResponseData();
        responseData.setUrl("http://hoge/");
        responseData.setResponseBody(data);
        responseData.setCharSet("ISO-8859-1");
        final ResultData resultData = htmlTransformer.transform(responseData);
        assertEquals("xyz", new String(resultData.getData()));
    }

    @Test
    public void test_transform_filelink() {
        String content = "<a href=\"test2.html\">test</a>";
        final byte[] data = new String(content).getBytes();
        final ResponseData responseData = new ResponseData();
        responseData.setUrl("http://hoge/test.html");
        responseData.setResponseBody(data);
        responseData.setCharSet("ISO-8859-1");
        responseData.setMimeType("text/html");
        final ResultData resultData = htmlTransformer.transform(responseData);
        assertEquals(content, new String(resultData.getData()));
        assertEquals(1, resultData.getChildUrlSet().size());
        assertEquals("http://hoge/test2.html", resultData.getChildUrlSet().iterator().next().getUrl());
    }

    @Test
    public void test_transform_urllink() {
        String content = "<a href=\"http://fuga/test.html\">test</a>";
        final byte[] data = new String(content).getBytes();
        final ResponseData responseData = new ResponseData();
        responseData.setUrl("http://hoge/test.html");
        responseData.setResponseBody(data);
        responseData.setCharSet("ISO-8859-1");
        responseData.setMimeType("text/html");
        final ResultData resultData = htmlTransformer.transform(responseData);
        assertEquals(content, new String(resultData.getData()));
        assertEquals(1, resultData.getChildUrlSet().size());
        assertEquals("http://fuga/test.html", resultData.getChildUrlSet().iterator().next().getUrl());
    }

    @Test
    public void test_transform_queryparam() {
        String content = "<a href=\"?q=hoge\">test</a>";
        final byte[] data = new String(content).getBytes();
        final ResponseData responseData = new ResponseData();
        responseData.setUrl("http://hoge/test.html");
        responseData.setResponseBody(data);
        responseData.setCharSet("ISO-8859-1");
        responseData.setMimeType("text/html");
        final ResultData resultData = htmlTransformer.transform(responseData);
        assertEquals(content, new String(resultData.getData()));
        assertEquals(1, resultData.getChildUrlSet().size());
        assertEquals("http://hoge/test.html?q=hoge", resultData.getChildUrlSet().iterator().next().getUrl());
    }

    @Test
    public void test_transform_null() {
        try {
            htmlTransformer.transform(null);
            fail();
        } catch (final CrawlerSystemException e) {}
    }

    @Test
    public void test_parseCharset() {
        String content;

        content = "<meta http-equiv=\"Content-Type\" content=\"text/html;charset=UTF-8\">";
        assertEquals("UTF-8", htmlTransformer.parseCharset(content));

        content = "<meta http-equiv=\"Content-Type\" content=\"text/html; charset=UTF-8\">";
        assertEquals("UTF-8", htmlTransformer.parseCharset(content));

        content = "<meta http-equiv=\"Content-Type\" content=\"text/html;charset = UTF-8\">";
        assertEquals("UTF-8", htmlTransformer.parseCharset(content));

        content = "<meta http-equiv=\"Content-Type\" content=\"text/html;charset=UTF-8 \">";
        assertEquals("UTF-8", htmlTransformer.parseCharset(content));

        content = "<meta http-equiv=\"Content-Type\" content=\"text/html;charset=Shift_JIS\">";
        assertEquals("Shift_JIS", htmlTransformer.parseCharset(content));

        content = "<meta http-equiv=\"Content-Type\" content=\"text/html;Charset=Shift_JIS\">";
        assertEquals("Shift_JIS", htmlTransformer.parseCharset(content));

        content = "<meta http-equiv=\"Content-Type\" content=\"text/html;charset=EUC-JP\">";
        assertEquals("EUC-JP", htmlTransformer.parseCharset(content));

    }

    @Test
    public void test_parseCharset_metaTagVariations() {
        String content;

        // upper case tag and attribute names
        content = "<META HTTP-EQUIV=\"Content-Type\" CONTENT=\"text/html; charset=EUC-JP\">";
        assertEquals("EUC-JP", htmlTransformer.parseCharset(content));

        // unquoted attribute values
        content = "<meta http-equiv=Content-Type content=text/html; charset=Shift_JIS>";
        assertEquals("Shift_JIS", htmlTransformer.parseCharset(content));

        // attributes split over several lines
        content = "<meta http-equiv=\"Content-Type\"\n      content=\"text/html; charset=Shift_JIS\">";
        assertEquals("Shift_JIS", htmlTransformer.parseCharset(content));

        // XHTML style self-closing tag
        content = "<meta http-equiv=\"Content-Type\" content=\"text/html; charset=Shift_JIS\" />";
        assertEquals("Shift_JIS", htmlTransformer.parseCharset(content));

        // the preloaded window cuts the tag before its closing quote and bracket
        content = "<html><head><meta http-equiv=\"Content-Type\" content=\"text/html; charset=Shift_JIS";
        assertEquals("Shift_JIS", htmlTransformer.parseCharset(content));

        // the declaration is preceded by other meta tags
        content = "<html><head><meta name=\"viewport\" content=\"width=device-width\">"
                + "<meta http-equiv=\"Content-Type\" content=\"text/html; charset=Shift_JIS\"></head>";
        assertEquals("Shift_JIS", htmlTransformer.parseCharset(content));
    }

    @Test
    public void test_parseCharset_html5ShortForm() {
        String content;

        // HTML5 spells the declaration as a charset attribute of its own. Only the content-type
        // form was recognised before, so a page like this declared nothing and was decoded as the
        // default rather than as what it said it was.
        content = "<meta charset=\"Shift_JIS\">";
        assertEquals("Shift_JIS", htmlTransformer.parseCharset(content));

        content = "<meta charset=\"UTF-8\">";
        assertEquals("UTF-8", htmlTransformer.parseCharset(content));

        // unquoted, single quoted, spaced around the equals sign, and upper case
        content = "<meta charset=EUC-JP>";
        assertEquals("EUC-JP", htmlTransformer.parseCharset(content));

        content = "<meta charset='Shift_JIS'>";
        assertEquals("Shift_JIS", htmlTransformer.parseCharset(content));

        content = "<meta charset = \"Shift_JIS\">";
        assertEquals("Shift_JIS", htmlTransformer.parseCharset(content));

        content = "<META CHARSET=\"Shift_JIS\">";
        assertEquals("Shift_JIS", htmlTransformer.parseCharset(content));

        // XHTML style self-closing tag, and a declaration preceded by other meta tags
        content = "<meta charset=\"Shift_JIS\" />";
        assertEquals("Shift_JIS", htmlTransformer.parseCharset(content));

        content = "<html><head><meta name=\"viewport\" content=\"width=device-width\">" + "<meta charset=\"Shift_JIS\"></head>";
        assertEquals("Shift_JIS", htmlTransformer.parseCharset(content));

        // the preloaded window cuts the tag before its closing quote and bracket
        content = "<html><head><meta charset=\"Shift_JIS";
        assertEquals("Shift_JIS", htmlTransformer.parseCharset(content));
    }

    @Test
    public void test_parseCharset_notAnAttributeNameOfItsOwn() {
        // "charset" has to start an attribute name; a longer name ending in it is not a
        // declaration, and neither is one outside any meta tag.
        assertNull(htmlTransformer.parseCharset("<meta data-charset=\"Shift_JIS\">"));
        assertNull(htmlTransformer.parseCharset("<div charset=\"Shift_JIS\">"));
    }

    @Test
    public void test_parseCharset_outsideMetaTag() {
        String content;

        // body text merely mentioning a content type must not be treated as a declaration
        content = "<html><head><title>test</title></head>" + "<body><p>Content-Type: text/html; charset=Shift_JIS</p></body></html>";
        assertNull(htmlTransformer.parseCharset(content));

        // a meta tag without a charset must not let the following text match
        content = "<html><head><meta name=\"viewport\" content=\"width=device-width\"></head>"
                + "<body>text/html; charset=EUC-JP</body></html>";
        assertNull(htmlTransformer.parseCharset(content));

        // an attribute of a non-meta tag must not match either
        content = "<html><body><span data-type=\"text/html; charset=EUC-JP\">x</span></body></html>";
        assertNull(htmlTransformer.parseCharset(content));

        // no declaration at all
        content = "<html><head><title>test</title></head><body>hello</body></html>";
        assertNull(htmlTransformer.parseCharset(content));
    }

    @Test
    public void test_transform_charsetInBodyText() throws Exception {
        // a UTF-8 page whose body only mentions a charset must keep its own encoding
        final String content = "<html><head><title>文字コード</title></head>" + "<body><p>Content-Type: text/html; charset=Shift_JIS</p>" //
                + "<p>こんにちは</p></body></html>";
        final ResponseData responseData = new ResponseData();
        responseData.setUrl("http://hoge/test.html");
        responseData.setResponseBody(content.getBytes(Constants.UTF_8));
        responseData.setMimeType("text/html");
        final ResultData resultData = htmlTransformer.transform(responseData);
        assertEquals(Constants.UTF_8, responseData.getCharSet());
        assertEquals(Constants.UTF_8, resultData.getEncoding());
        assertEquals(content, new String(resultData.getData(), resultData.getEncoding()));
    }

    @Test
    public void test_transform_charsetInMetaTag() throws Exception {
        // a declared charset is still honoured
        final String content = "<html><head><meta http-equiv=\"Content-Type\" content=\"text/html; charset=Shift_JIS\">"
                + "</head><body><p>こんにちは</p></body></html>";
        final ResponseData responseData = new ResponseData();
        responseData.setUrl("http://hoge/test.html");
        responseData.setResponseBody(content.getBytes("Shift_JIS"));
        responseData.setMimeType("text/html");
        final ResultData resultData = htmlTransformer.transform(responseData);
        assertEquals("windows-31j", responseData.getCharSet());
        assertEquals("windows-31j", resultData.getEncoding());
        assertEquals(content, new String(resultData.getData(), resultData.getEncoding()));
    }

    // a page that declares Shift_JIS is written with the NEC and IBM extension characters, which only windows-31j has
    @Test
    public void test_transform_charsetInMetaTagWindows31jExtensionCharacters() throws Exception {
        final String content = "<html><head><meta charset=\"Shift_JIS\"></head><body><p>%s</p></body></html>";
        final String text = "①㈱ 納品書 ㈲日本電気 髙橋﨑山";
        final ResponseData responseData = new ResponseData();
        responseData.setUrl("http://hoge/test.html");
        responseData.setResponseBody(String.format(content, text).getBytes("windows-31j"));
        responseData.setMimeType("text/html");
        final ResultData resultData = htmlTransformer.transform(responseData);
        assertEquals("windows-31j", responseData.getCharSet());
        assertEquals(String.format(content, text), new String(resultData.getData(), resultData.getEncoding()));
    }

    @Test
    public void test_transform_charsetInMetaTagEucJpExtensionCharacters() throws Exception {
        final String content = "<html><head><meta charset=\"EUC-JP\"></head><body><p>%s</p></body></html>";
        final String text = "①㈱ 納品書 ㈲日本電気 髙橋﨑山";
        final ResponseData responseData = new ResponseData();
        responseData.setUrl("http://hoge/test.html");
        responseData.setResponseBody(String.format(content, text).getBytes("x-eucJP-Open"));
        responseData.setMimeType("text/html");
        final ResultData resultData = htmlTransformer.transform(responseData);
        assertEquals(String.format(content, text), new String(resultData.getData(), resultData.getEncoding()));
    }

    // a Western page that declares ISO-8859-1 is written with the curly quotes, dashes and euro sign of windows-1252 (0x80-0x9F),
    // and a browser decodes it as windows-1252 (WHATWG Encoding Standard)
    @Test
    public void test_transform_charsetInMetaTagIso88591Windows1252Characters() throws Exception {
        final String content = "<html><head><meta charset=\"iso-8859-1\"></head><body><p>%s</p></body></html>";
        final String text = "Caf\u00e9 \u20ac10 \u2019quoted\u2019 \u201cdouble\u201d \u2013 dash";
        final ResponseData responseData = new ResponseData();
        responseData.setUrl("http://hoge/test.html");
        responseData.setResponseBody(String.format(content, text).getBytes("windows-1252"));
        responseData.setMimeType("text/html");
        final ResultData resultData = htmlTransformer.transform(responseData);
        assertEquals("windows-1252", responseData.getCharSet());
        assertEquals(String.format(content, text), new String(resultData.getData(), resultData.getEncoding()));
    }

    @Test
    public void test_decodeAs_latin1AndAscii() {
        assertEquals("windows-1252", TikaExtractor.decodeAs("ISO-8859-1"));
        assertEquals("windows-1252", TikaExtractor.decodeAs("latin1"));
        assertEquals("windows-1252", TikaExtractor.decodeAs("US-ASCII"));
        assertEquals("windows-31j", TikaExtractor.decodeAs("Shift_JIS"));
        assertEquals("UTF-8", TikaExtractor.decodeAs("UTF-8"));
        assertEquals("no-such-charset", TikaExtractor.decodeAs("no-such-charset"));
    }

    @Test
    public void test_transform_charsetReportedByClient() throws Exception {
        // a page that declares nothing is decoded with the charset the client reported, e.g. from the Content-Type header,
        // as windows-31j, which has all the characters of Shift_JIS and the extension characters of NEC and IBM
        final String content = "<html><head><title>文字コード</title></head><body><p>こんにちは</p></body></html>";
        final ResponseData responseData = new ResponseData();
        responseData.setUrl("http://hoge/test.html");
        responseData.setResponseBody(content.getBytes("Shift_JIS"));
        responseData.setCharSet("Shift_JIS");
        responseData.setMimeType("text/html");
        final ResultData resultData = htmlTransformer.transform(responseData);
        assertEquals("windows-31j", responseData.getCharSet());
        assertEquals("windows-31j", resultData.getEncoding());
        assertEquals(content, new String(resultData.getData(), resultData.getEncoding()));
    }

    @Test
    public void test_transform_charsetInMetaTagOverridesClient() throws Exception {
        // the page's own declaration wins over the charset the client reported
        final String content = "<html><head><meta http-equiv=\"Content-Type\" content=\"text/html; charset=Shift_JIS\">"
                + "</head><body><p>こんにちは</p></body></html>";
        final ResponseData responseData = new ResponseData();
        responseData.setUrl("http://hoge/test.html");
        responseData.setResponseBody(content.getBytes("Shift_JIS"));
        responseData.setCharSet("EUC-JP");
        responseData.setMimeType("text/html");
        final ResultData resultData = htmlTransformer.transform(responseData);
        assertEquals("windows-31j", responseData.getCharSet());
        assertEquals(content, new String(resultData.getData(), resultData.getEncoding()));
    }

    @Test
    public void test_transform_unsupportedCharsetReportedByClient() throws Exception {
        final String content = "<html><head><title>文字コード</title></head><body><p>こんにちは</p></body></html>";
        final ResponseData responseData = new ResponseData();
        responseData.setUrl("http://hoge/test.html");
        responseData.setResponseBody(content.getBytes(Constants.UTF_8));
        responseData.setCharSet("no-such-charset");
        responseData.setMimeType("text/html");
        final ResultData resultData = htmlTransformer.transform(responseData);
        assertEquals(Constants.UTF_8, responseData.getCharSet());
        assertEquals(content, new String(resultData.getData(), resultData.getEncoding()));
    }

    @Test
    public void test_transform_defaultEncodingOnlyWithoutClientCharset() throws Exception {
        htmlTransformer.setDefaultEncoding("Shift_JIS");
        final String content = "<html><head><title>文字コード</title></head><body><p>こんにちは</p></body></html>";

        // nothing reported and nothing declared
        final ResponseData noCharset = new ResponseData();
        noCharset.setUrl("http://hoge/test.html");
        noCharset.setResponseBody(content.getBytes("Shift_JIS"));
        noCharset.setMimeType("text/html");
        htmlTransformer.transform(noCharset);
        assertEquals("windows-31j", noCharset.getCharSet());

        // the client reported a charset, which is not replaced by the default
        final ResponseData reported = new ResponseData();
        reported.setUrl("http://hoge/test.html");
        reported.setResponseBody(content.getBytes(Constants.UTF_8));
        reported.setCharSet(Constants.UTF_8);
        reported.setMimeType("text/html");
        htmlTransformer.transform(reported);
        assertEquals(Constants.UTF_8, reported.getCharSet());
    }

    private static final String JAPANESE_PAGE =
            "<html><head><title>検索システム</title></head><body><p>日本語のテキストを検索システムに登録するための文章です。</p></body></html>";

    private ResponseData newUndeclaredPage(final String charset, final String reportedCharset) throws Exception {
        final ResponseData responseData = new ResponseData();
        responseData.setUrl("http://hoge/test.html");
        responseData.setResponseBody(JAPANESE_PAGE.getBytes(charset));
        responseData.setCharSet(reportedCharset);
        responseData.setMimeType("text/html");
        return responseData;
    }

    @Test
    public void test_transform_undeclaredCharsetIsDetectedFromBytes() throws Exception {
        // no meta, and nothing reported by the client (or UTF-8, which the HTTP client reports when the header has none)
        for (final String reported : new String[] { null, Constants.UTF_8 }) {
            for (final String charset : new String[] { "windows-31j", "EUC-JP", Constants.UTF_8 }) {
                final ResponseData responseData = newUndeclaredPage(charset, reported);
                final ResultData resultData = htmlTransformer.transform(responseData);
                assertEquals(JAPANESE_PAGE, new String(resultData.getData(), resultData.getEncoding()));
                assertEquals(resultData.getEncoding(), responseData.getCharSet());
            }
        }
    }

    // the characters of the NEC row 13 and the IBM extensions are in windows-31j, but not in Shift_JIS
    @Test
    public void test_transform_undeclaredWindows31jExtensionCharacters() throws Exception {
        final String page = "<html><head><title>検索システム</title></head><body><p>①㈱ 納品書 ㈲日本電気 日本語のテキストを検索システムに登録するための文章です。</p></body></html>";
        for (final String reported : new String[] { null, Constants.UTF_8, "Shift_JIS" }) {
            final ResponseData responseData = new ResponseData();
            responseData.setUrl("http://hoge/test.html");
            responseData.setResponseBody(page.getBytes("windows-31j"));
            responseData.setCharSet(reported);
            responseData.setMimeType("text/html");
            final ResultData resultData = htmlTransformer.transform(responseData);
            assertEquals(page, new String(resultData.getData(), resultData.getEncoding()));
        }
    }

    @Test
    public void test_transform_undeclaredCharsetIsDetectedWithDefaultEncoding() throws Exception {
        htmlTransformer.setDefaultEncoding("ISO-8859-1");
        final ResponseData responseData = newUndeclaredPage("EUC-JP", null);
        final ResultData resultData = htmlTransformer.transform(responseData);
        assertEquals(JAPANESE_PAGE, new String(resultData.getData(), resultData.getEncoding()));
    }

    @Test
    public void test_transform_asciiPageKeepsReportedCharset() throws Exception {
        final String content = "<html><head><title>Title</title></head><body>plain text</body></html>";

        final ResponseData reported = new ResponseData();
        reported.setUrl("http://hoge/test.html");
        reported.setResponseBody(content.getBytes(Constants.UTF_8));
        reported.setCharSet("ISO-8859-1");
        reported.setMimeType("text/html");
        htmlTransformer.transform(reported);
        assertEquals("ISO-8859-1", reported.getCharSet());

        htmlTransformer.setDefaultEncoding("Shift_JIS");
        final ResponseData none = new ResponseData();
        none.setUrl("http://hoge/test.html");
        none.setResponseBody(content.getBytes(Constants.UTF_8));
        none.setMimeType("text/html");
        htmlTransformer.transform(none);
        assertEquals("Shift_JIS", none.getCharSet());
    }

    // a Western page whose Content-Type header declares ISO-8859-1 (or US-ASCII) and whose bytes are windows-1252: the
    // detector takes a short Western text for another single-byte charset, such as IBM852 or x-MacRoman, which turns the
    // 0x9C of the oe ligature into another letter
    @Test
    public void test_transform_reportedIso88591Windows1252Characters() throws Exception {
        final String content = "<html><head><title>t</title></head><body><p>%s</p></body></html>";
        for (final String text : new String[] { "na\u00efve fa\u00e7ade \u0153uvre",
                "Les \u0153uvres d\u2019art \u2014 \u00ab na\u00efve \u00bb" }) {
            for (final String reported : new String[] { "ISO-8859-1", "US-ASCII", "windows-1252" }) {
                final ResponseData responseData = new ResponseData();
                responseData.setUrl("http://hoge/test.html");
                responseData.setResponseBody(String.format(content, text).getBytes("windows-1252"));
                responseData.setCharSet(reported);
                responseData.setMimeType("text/html");
                final ResultData resultData = htmlTransformer.transform(responseData);
                assertEquals("windows-1252", responseData.getCharSet());
                assertEquals(String.format(content, text), new String(resultData.getData(), resultData.getEncoding()));
            }
        }
    }

    // a declared ISO-8859-1 does not hold against the bytes of a multi-byte charset, such as the ISO-8859-1 that a web
    // server adds to a Content-Type header by default
    @Test
    public void test_transform_reportedIso88591MultiByteCharsetIsDetected() throws Exception {
        for (final String charset : new String[] { "windows-31j", "EUC-JP", Constants.UTF_8 }) {
            final ResponseData responseData = newUndeclaredPage(charset, "ISO-8859-1");
            final ResultData resultData = htmlTransformer.transform(responseData);
            assertEquals(JAPANESE_PAGE, new String(resultData.getData(), resultData.getEncoding()));
        }
    }

    @Test
    public void test_transform_utf8WithBomWithoutDeclaration() throws Exception {
        final byte[] body = JAPANESE_PAGE.getBytes(Constants.UTF_8);
        final byte[] withBom = new byte[body.length + 3];
        withBom[0] = (byte) 0xEF;
        withBom[1] = (byte) 0xBB;
        withBom[2] = (byte) 0xBF;
        System.arraycopy(body, 0, withBom, 3, body.length);
        final ResponseData responseData = new ResponseData();
        responseData.setUrl("http://hoge/test.html");
        responseData.setResponseBody(withBom);
        responseData.setMimeType("text/html");
        htmlTransformer.transform(responseData);
        assertEquals(Constants.UTF_8, responseData.getCharSet());
    }

    @Test
    public void test_transform_reportedCharsetThatAgreesWithBytesIsKept() throws Exception {
        for (final String charset : new String[] { "windows-31j", "EUC-JP", Constants.UTF_8 }) {
            final ResponseData responseData = newUndeclaredPage(charset, charset);
            final ResultData resultData = htmlTransformer.transform(responseData);
            assertEquals(JAPANESE_PAGE, new String(resultData.getData(), resultData.getEncoding()));
        }
    }

    @Test
    public void test_getDuplicateUrl() {
        String url;

        url = "http://hoge/index.html";
        assertEquals(RequestDataBuilder.newRequestData().url(url + "/").build(),
                htmlTransformer.getDuplicateUrl(RequestDataBuilder.newRequestData().url(url).build()));

        url = "http://hoge/";
        assertEquals(RequestDataBuilder.newRequestData().url("http://hoge").build(),
                htmlTransformer.getDuplicateUrl(RequestDataBuilder.newRequestData().url(url).build()));

    }

    @Test
    public void test_normalizeUrl() {
        String url;

        url = "http://hoge/index 123.html";
        assertEquals("http://hoge/index%20123.html", htmlTransformer.normalizeUrl(url));

        url = "http://hoge/index.html";
        assertEquals(url, htmlTransformer.normalizeUrl(url));

        url = "http://hoge/index.html?a=1";
        assertEquals(url, htmlTransformer.normalizeUrl(url));

        url = "http://hoge/index.html?a=1&b=2";
        assertEquals(url, htmlTransformer.normalizeUrl(url));

        url = "http://hoge/index.html#hoge";
        assertEquals("http://hoge/index.html", htmlTransformer.normalizeUrl(url));

        url = "http://hoge/index.html#";
        assertEquals("http://hoge/index.html", htmlTransformer.normalizeUrl(url));

        url = "http://hoge/index.html;jsessionid=hoge";
        assertEquals("http://hoge/index.html", htmlTransformer.normalizeUrl(url));

        url = "http://hoge/index.html;jsessionid=hoge.fuga";
        assertEquals("http://hoge/index.html", htmlTransformer.normalizeUrl(url));

        url = "http://hoge/index.html;jsessionid=hoge?a=1";
        assertEquals("http://hoge/index.html?a=1", htmlTransformer.normalizeUrl(url));

        url = "http://hoge/index.html;jsessionid=hoge.fuga?a=1";
        assertEquals("http://hoge/index.html?a=1", htmlTransformer.normalizeUrl(url));

        url = "http://hoge/index.html;jsessionid=hoge?a=1&b=2";
        assertEquals("http://hoge/index.html?a=1&b=2", htmlTransformer.normalizeUrl(url));

        url = "http://hoge/index.html;jsessionid=hoge#HOGE";
        assertEquals("http://hoge/index.html", htmlTransformer.normalizeUrl(url));

        url = "http://hoge/index.html;jsessionid=hoge?a=1#HOGE";
        assertEquals("http://hoge/index.html?a=1", htmlTransformer.normalizeUrl(url));

        url = "http://hoge/./index.html";
        assertEquals("http://hoge/index.html", htmlTransformer.normalizeUrl(url));

        url = "http://hoge/a/index.html";
        assertEquals("http://hoge/a/index.html", htmlTransformer.normalizeUrl(url));

        url = "://hoge/index.html";
        assertEquals("://hoge/index.html", htmlTransformer.normalizeUrl(url));

        url = "://hoge//index.html";
        assertEquals("://hoge/index.html", htmlTransformer.normalizeUrl(url));

        url = "http://hoge//index.html";
        assertEquals("http://hoge/index.html", htmlTransformer.normalizeUrl(url));

        url = "http://hoge//a/.././//index.html";
        assertEquals("http://hoge/index.html", htmlTransformer.normalizeUrl(url));

        // invalid cases
        url = "http://hoge/index.html;jsessionid";
        assertEquals("http://hoge/index.html;jsessionid", htmlTransformer.normalizeUrl(url));

        url = "http://hoge/index.html;jsessionid?a=1#HOGE";
        assertEquals("http://hoge/index.html;jsessionid?a=1", htmlTransformer.normalizeUrl(url));

        url = "http://hoge/aaa/../index.html";
        assertEquals("http://hoge/index.html", htmlTransformer.normalizeUrl(url));

        url = "http://hoge/aaa/bbb/../../index.html";
        assertEquals("http://hoge/index.html", htmlTransformer.normalizeUrl(url));

        url = "/../index.html";
        assertEquals(url, htmlTransformer.normalizeUrl(url));

        url = "/../../index.html";
        assertEquals("/index.html", htmlTransformer.normalizeUrl(url));

        url = "/../../../index.html";
        assertEquals("/../index.html", htmlTransformer.normalizeUrl(url));
    }

    @Test
    public void test_getData() throws Exception {
        final String value = "<html><body>hoge</body></html>";
        final AccessResultDataImpl accessResultDataImpl = new AccessResultDataImpl();
        accessResultDataImpl.setData(value.getBytes());
        accessResultDataImpl.setEncoding(Constants.UTF_8);
        accessResultDataImpl.setTransformerName("htmlTransformer");

        final Object obj = htmlTransformer.getData(accessResultDataImpl);
        assertEquals(value, obj);
    }

    @Test
    public void test_getData_wrongName() throws Exception {
        final String value = "<html><body>hoge</body></html>";
        final AccessResultDataImpl accessResultDataImpl = new AccessResultDataImpl();
        accessResultDataImpl.setData(value.getBytes());
        accessResultDataImpl.setEncoding(Constants.UTF_8);
        accessResultDataImpl.setTransformerName("transformer");

        try {
            htmlTransformer.getData(accessResultDataImpl);
            fail();
        } catch (final CrawlerSystemException e) {

        }
    }

    @Test
    public void test_getData_nullData() throws Exception {
        final AccessResultDataImpl accessResultDataImpl = new AccessResultDataImpl();
        accessResultDataImpl.setData(null);
        accessResultDataImpl.setEncoding(Constants.UTF_8);
        accessResultDataImpl.setTransformerName("htmlTransformer");

        final Object obj = htmlTransformer.getData(accessResultDataImpl);
        assertNull(obj);
    }

    @Test
    public void test_isValidPath_valid() {
        String value;

        value = "hoge.html";
        assertTrue(htmlTransformer.isValidPath(value));

        value = "./hoge.html";
        assertTrue(htmlTransformer.isValidPath(value));

        value = "/hoge.html";
        assertTrue(htmlTransformer.isValidPath(value));

        value = "http://www.seasar.org/hoge.html";
        assertTrue(htmlTransformer.isValidPath(value));

        value = "a javascript:...";
        assertTrue(htmlTransformer.isValidPath(value));

    }

    @Test
    public void test_isValidPath_invalid() {
        String value;

        value = "javascript:...";
        assertFalse(htmlTransformer.isValidPath(value));

        value = "mailto:...";
        assertFalse(htmlTransformer.isValidPath(value));

        value = "irc:...";
        assertFalse(htmlTransformer.isValidPath(value));

        value = " javascript:...";
        assertFalse(htmlTransformer.isValidPath(value));

        value = " mailto:...";
        assertFalse(htmlTransformer.isValidPath(value));

        value = " irc:...";
        assertFalse(htmlTransformer.isValidPath(value));

        value = "JAVASCRIPT:...";
        assertFalse(htmlTransformer.isValidPath(value));

        value = "MAILTO:...";
        assertFalse(htmlTransformer.isValidPath(value));

        value = "IRC:...";
        assertFalse(htmlTransformer.isValidPath(value));
    }

    @Test
    public void test_isValidPath_blank() {
        String value;

        value = null;
        assertFalse(htmlTransformer.isValidPath(value));

        value = "";
        assertFalse(htmlTransformer.isValidPath(value));

        value = " ";
        assertFalse(htmlTransformer.isValidPath(value));
    }

    @Test
    public void test_encodeUrl_valid() {
        String url = "http://TEST.com/hoge/;jsessionid?p=id&test=テスト&u=18718&v=123%3d#test";
        String result = "http://TEST.com/hoge/;jsessionid?p=id&test=%E3%83%86%E3%82%B9%E3%83%88&u=18718&v=123%3d#test";
        assertEquals(result, htmlTransformer.encodeUrl(url, "UTF-8"));

        url = ".-*_:/+%=&?#[]@~!$'(),;";
        result = ".-*_:/+%=&?#[]@~!$'(),;";
        assertEquals(result, htmlTransformer.encodeUrl(url, "UTF-8"));

        url = "http://example.com/a\uD83D\uDE00b.html";
        result = "http://example.com/a%F0%9F%98%80b.html";
        assertEquals(result, htmlTransformer.encodeUrl(url, "UTF-8"));
    }

    @Test
    public void test_isSupportedCharset_valid() {
        assertTrue(htmlTransformer.isSupportedCharset("UTF-8"));
        assertTrue(htmlTransformer.isSupportedCharset("EUC-JP"));
        assertTrue(htmlTransformer.isSupportedCharset("Shift_JIS"));
    }

    @Test
    public void test_isSupportedCharset_invalid() {
        assertFalse(htmlTransformer.isSupportedCharset("aaa"));
        assertFalse(htmlTransformer.isSupportedCharset(" "));
        assertFalse(htmlTransformer.isSupportedCharset(null));
    }

    @Test
    public void test_transform_relativeUrlWithSpace() {
        String content = "<a href=\"page 2.html\">test</a>";
        final byte[] data = new String(content).getBytes();
        final ResponseData responseData = new ResponseData();
        responseData.setUrl("http://hoge/dir/test.html");
        responseData.setResponseBody(data);
        responseData.setCharSet("UTF-8");
        responseData.setMimeType("text/html");
        final ResultData resultData = htmlTransformer.transform(responseData);
        assertEquals(1, resultData.getChildUrlSet().size());
        assertEquals("http://hoge/dir/page%202.html", resultData.getChildUrlSet().iterator().next().getUrl());
    }

    @Test
    public void test_transform_absolutePathWithSpace() {
        String content = "<a href=\"/path with space/page.html\">test</a>";
        final byte[] data = new String(content).getBytes();
        final ResponseData responseData = new ResponseData();
        responseData.setUrl("http://hoge/dir/test.html");
        responseData.setResponseBody(data);
        responseData.setCharSet("UTF-8");
        responseData.setMimeType("text/html");
        final ResultData resultData = htmlTransformer.transform(responseData);
        assertEquals(1, resultData.getChildUrlSet().size());
        assertEquals("http://hoge/path%20with%20space/page.html", resultData.getChildUrlSet().iterator().next().getUrl());
    }

    @Test
    public void test_transform_protocolRelativeWithSpace() {
        String content = "<a href=\"//cdn.example.com/a b.js\">test</a>";
        final byte[] data = new String(content).getBytes();
        final ResponseData responseData = new ResponseData();
        responseData.setUrl("http://hoge/test.html");
        responseData.setResponseBody(data);
        responseData.setCharSet("UTF-8");
        responseData.setMimeType("text/html");
        final ResultData resultData = htmlTransformer.transform(responseData);
        assertEquals(1, resultData.getChildUrlSet().size());
        assertEquals("http://cdn.example.com/a%20b.js", resultData.getChildUrlSet().iterator().next().getUrl());
    }

    @Test
    public void test_transform_parentTraversalWithSpace() {
        String content = "<a href=\"../page 2.html\">test</a>";
        final byte[] data = new String(content).getBytes();
        final ResponseData responseData = new ResponseData();
        responseData.setUrl("http://hoge/dir/sub/test.html");
        responseData.setResponseBody(data);
        responseData.setCharSet("UTF-8");
        responseData.setMimeType("text/html");
        final ResultData resultData = htmlTransformer.transform(responseData);
        assertEquals(1, resultData.getChildUrlSet().size());
        assertEquals("http://hoge/dir/page%202.html", resultData.getChildUrlSet().iterator().next().getUrl());
    }

    @Test
    public void test_transform_parentTraversalAboveRootWithSpace() {
        String content = "<a href=\"/../page 2.html\">test</a>";
        final byte[] data = new String(content).getBytes();
        final ResponseData responseData = new ResponseData();
        responseData.setUrl("http://hoge/test.html");
        responseData.setResponseBody(data);
        responseData.setCharSet("UTF-8");
        responseData.setMimeType("text/html");
        final ResultData resultData = htmlTransformer.transform(responseData);
        assertEquals(1, resultData.getChildUrlSet().size());
        assertEquals("http://hoge/page%202.html", resultData.getChildUrlSet().iterator().next().getUrl());
    }

    @Test
    public void test_transform_parentTraversalFromRootWithSpace() {
        String content = "<a href=\"../page 2.html\">test</a>";
        final byte[] data = new String(content).getBytes();
        final ResponseData responseData = new ResponseData();
        responseData.setUrl("http://hoge/test.html");
        responseData.setResponseBody(data);
        responseData.setCharSet("UTF-8");
        responseData.setMimeType("text/html");
        final ResultData resultData = htmlTransformer.transform(responseData);
        assertEquals(1, resultData.getChildUrlSet().size());
        assertEquals("http://hoge/page%202.html", resultData.getChildUrlSet().iterator().next().getUrl());
    }

    @Test
    public void test_transform_urlWithBrackets() {
        String content = "<a href=\"page[1].html\">test</a>";
        final byte[] data = new String(content).getBytes();
        final ResponseData responseData = new ResponseData();
        responseData.setUrl("http://hoge/dir/test.html");
        responseData.setResponseBody(data);
        responseData.setCharSet("UTF-8");
        responseData.setMimeType("text/html");
        final ResultData resultData = htmlTransformer.transform(responseData);
        assertEquals(1, resultData.getChildUrlSet().size());
        assertEquals("http://hoge/dir/page[1].html", resultData.getChildUrlSet().iterator().next().getUrl());
    }

    @Test
    public void test_transform_urlWithPercent() {
        String content = "<a href=\"100%25/done.html\">test</a>";
        final byte[] data = new String(content).getBytes();
        final ResponseData responseData = new ResponseData();
        responseData.setUrl("http://hoge/dir/test.html");
        responseData.setResponseBody(data);
        responseData.setCharSet("UTF-8");
        responseData.setMimeType("text/html");
        final ResultData resultData = htmlTransformer.transform(responseData);
        assertEquals(1, resultData.getChildUrlSet().size());
        assertEquals("http://hoge/dir/100%25/done.html", resultData.getChildUrlSet().iterator().next().getUrl());
    }

    @Test
    public void test_transform_fragmentOnly() {
        String content = "<a href=\"#section1\">test</a>";
        final byte[] data = new String(content).getBytes();
        final ResponseData responseData = new ResponseData();
        responseData.setUrl("http://hoge/test.html");
        responseData.setResponseBody(data);
        responseData.setCharSet("UTF-8");
        responseData.setMimeType("text/html");
        final ResultData resultData = htmlTransformer.transform(responseData);
        assertEquals(0, resultData.getChildUrlSet().size());
    }

    @Test
    public void test_transform_parentTraversalAboveRoot() {
        String content = "<a href=\"/../../../page.html\">test</a>";
        final byte[] data = new String(content).getBytes();
        final ResponseData responseData = new ResponseData();
        responseData.setUrl("http://hoge/test.html");
        responseData.setResponseBody(data);
        responseData.setCharSet("UTF-8");
        responseData.setMimeType("text/html");
        final ResultData resultData = htmlTransformer.transform(responseData);
        assertEquals(1, resultData.getChildUrlSet().size());
        assertEquals("http://hoge/page.html", resultData.getChildUrlSet().iterator().next().getUrl());
    }

    @Test
    public void test_transform_parentTraversalWithQuery() {
        String content = "<a href=\"/../page.html?q=test\">test</a>";
        final byte[] data = new String(content).getBytes();
        final ResponseData responseData = new ResponseData();
        responseData.setUrl("http://hoge/dir/test.html");
        responseData.setResponseBody(data);
        responseData.setCharSet("UTF-8");
        responseData.setMimeType("text/html");
        final ResultData resultData = htmlTransformer.transform(responseData);
        assertEquals(1, resultData.getChildUrlSet().size());
        assertEquals("http://hoge/page.html?q=test", resultData.getChildUrlSet().iterator().next().getUrl());
    }

    private Document parseHtml(final String html) throws Exception {
        final DOMParser parser = htmlTransformer.getDomParser();
        parser.parse(new InputSource(new StringReader(html)));
        return parser.getDocument();
    }

    // -----------------------------------------------------
    //                                        storeChildUrls
    //                                        ---------------
    @Test
    public void test_storeChildUrls_withPreParsedDocument() throws Exception {
        // The 3-arg overload, given a Document already parsed by the caller, must discover the
        // same child URLs as the 2-arg overload that parses the response body itself.
        final String content = "<html><body>"//
                + "<a href=\"test2.html\">test</a>"//
                + "<a href=\"http://fuga/other.html\">other</a>"//
                + "<base href=\"http://hoge/base/\">"//
                + "</body></html>";

        final ResponseData responseData1 = new ResponseData();
        responseData1.setUrl("http://hoge/test.html");
        responseData1.setResponseBody(content.getBytes());
        responseData1.setCharSet("UTF-8");
        responseData1.setMimeType("text/html");
        final ResultData expected = new ResultData();
        htmlTransformer.storeChildUrls(responseData1, expected);

        final ResponseData responseData2 = new ResponseData();
        responseData2.setUrl("http://hoge/test.html");
        responseData2.setResponseBody(content.getBytes());
        responseData2.setCharSet("UTF-8");
        responseData2.setMimeType("text/html");
        final Document document = parseHtml(content);
        final ResultData actual = new ResultData();
        htmlTransformer.storeChildUrls(responseData2, actual, document);

        final List<String> expectedUrls = expected.getChildUrlSet().stream().map(RequestData::getUrl).sorted().collect(Collectors.toList());
        final List<String> actualUrls = actual.getChildUrlSet().stream().map(RequestData::getUrl).sorted().collect(Collectors.toList());
        assertEquals(2, expectedUrls.size());
        assertEquals(expectedUrls, actualUrls);
    }

    @Test
    public void test_storeChildUrls_twoArgDelegatesToThreeArg() throws Exception {
        // The 2-arg overload must still work end-to-end (parse + extract) for existing callers.
        final String content = "<a href=\"child.html\">link</a>";
        final ResponseData responseData = new ResponseData();
        responseData.setUrl("http://hoge/test.html");
        responseData.setResponseBody(content.getBytes());
        responseData.setCharSet("UTF-8");
        responseData.setMimeType("text/html");
        final ResultData resultData = new ResultData();
        htmlTransformer.storeChildUrls(responseData, resultData);

        assertEquals(1, resultData.getChildUrlSet().size());
        assertEquals("http://hoge/child.html", resultData.getChildUrlSet().iterator().next().getUrl());
    }

    // -----------------------------------------------------
    //                                           getBaseHref
    //                                           -----------
    @Test
    public void test_getBaseHref() throws Exception {
        final Document document = parseHtml("<html><head><base href=\"http://example.com/foo/\"></head><body></body></html>");
        assertEquals("http://example.com/foo/", htmlTransformer.getBaseHref(document));
    }

    @Test
    public void test_getBaseHref_www() throws Exception {
        // A bare "www." base href is completed with the http:// scheme.
        final Document document = parseHtml("<html><head><base href=\"www.example.com/\"></head><body></body></html>");
        assertEquals("http://www.example.com/", htmlTransformer.getBaseHref(document));
    }

    @Test
    public void test_getBaseHref_none() throws Exception {
        final Document document = parseHtml("<html><head></head><body></body></html>");
        assertNull(htmlTransformer.getBaseHref(document));
    }

    @Test
    public void test_getBaseHref_noHrefAttribute() throws Exception {
        // A <base> element without an href attribute yields null.
        final Document document = parseHtml("<html><head><base target=\"_blank\"></head><body></body></html>");
        assertNull(htmlTransformer.getBaseHref(document));
    }

    // -----------------------------------------------------
    //                                 getUrlFromTagAttribute
    //                                 ----------------------
    @Test
    public void test_getUrlFromTagAttribute() throws Exception {
        final Document document = parseHtml("<html><body><a href=\"child.html\">link</a></body></html>");
        final List<String> urlList =
                htmlTransformer.getUrlFromTagAttribute(new URL("http://example.com/"), document, "//A", "href", "UTF-8");
        assertEquals(1, urlList.size());
        assertEquals("http://example.com/child.html", urlList.get(0));
    }

    @Test
    public void test_getUrlFromTagAttribute_multipleNodesAndInvalidPath() throws Exception {
        // Every matching node yields a URL, but isValidPath skips invalid schemes (javascript:).
        final Document document = parseHtml("<html><body>"//
                + "<a href=\"a.html\">a</a>"//
                + "<a href=\"javascript:void(0)\">js</a>"//
                + "<a href=\"b.html\">b</a>"//
                + "</body></html>");
        final List<String> urlList =
                htmlTransformer.getUrlFromTagAttribute(new URL("http://example.com/"), document, "//A", "href", "UTF-8");
        assertEquals(2, urlList.size());
        assertEquals("http://example.com/a.html", urlList.get(0));
        assertEquals("http://example.com/b.html", urlList.get(1));
    }

    @Test
    public void test_getUrlFromTagAttribute_invalidXPath() throws Exception {
        // An invalid child-URL XPath must be caught and yield an empty list rather than fail.
        // The same document with a valid expression yields a URL, proving the empty result is
        // caused by the malformed expression rather than an empty/link-less document.
        final Document document = parseHtml("<html><body><a href=\"child.html\">link</a></body></html>");
        final URL baseUrl = new URL("http://example.com/");
        assertEquals(1, htmlTransformer.getUrlFromTagAttribute(baseUrl, document, "//A", "href", "UTF-8").size());

        final List<String> urlList = htmlTransformer.getUrlFromTagAttribute(baseUrl, document, "//A[1", "href", "UTF-8");
        assertNotNull(urlList);
        assertTrue(urlList.isEmpty());
    }
}
