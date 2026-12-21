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
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.codelibs.core.io.CloseableUtil;
import org.codelibs.core.io.ResourceUtil;
import org.codelibs.fess.crawler.container.StandardCrawlerContainer;
import org.codelibs.fess.crawler.entity.ExtractData;
import org.codelibs.fess.crawler.exception.CrawlerSystemException;
import org.codelibs.fess.crawler.exception.UnsupportedExtractException;
import org.dbflute.utflute.core.PlainTestCase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.Timeout;

/**
 * @author shinsuke
 *
 */
public class PsExtractorTest extends PlainTestCase {
    private static final Logger logger = LogManager.getLogger(PsExtractorTest.class);

    public PsExtractor psExtractor;

    @Override
    protected void setUp(final TestInfo testInfo) throws Exception {
        super.setUp(testInfo);
        StandardCrawlerContainer container = new StandardCrawlerContainer().singleton("psExtractor", PsExtractor.class);
        psExtractor = container.getComponent("psExtractor");
    }

    @Test
    public void test_getText() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/test.ps");
        final String content = psExtractor.getText(in, null).getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("Hello World"));
        assertTrue(content.contains("test of PostScript"));
    }

    @Test
    public void test_getText_null() {
        try {
            psExtractor.getText(null, null);
            fail();
        } catch (final CrawlerSystemException e) {
            // NOP
        }
    }

    @Test
    public void test_getText_hexString() {
        final String ps = "%!PS\n72 700 moveto\n<48656C6C6F> show\nshowpage\n";
        final InputStream in = new ByteArrayInputStream(ps.getBytes(StandardCharsets.UTF_8));
        final String content = psExtractor.getText(in, null).getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("Hello"));
    }

    @Test
    public void test_getText_escapedString() {
        final String ps = "%!PS\n72 700 moveto\n(Hello\\nWorld) show\nshowpage\n";
        final InputStream in = new ByteArrayInputStream(ps.getBytes(StandardCharsets.UTF_8));
        final String content = psExtractor.getText(in, null).getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("Hello"));
        assertTrue(content.contains("World"));
    }

    @Test
    public void test_getText_nestedParens() {
        final String ps = "%!PS\n72 700 moveto\n(Hello \\(World\\)) show\nshowpage\n";
        final InputStream in = new ByteArrayInputStream(ps.getBytes(StandardCharsets.UTF_8));
        final String content = psExtractor.getText(in, null).getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("Hello (World)"));
    }

    @Test
    public void test_getText_empty() {
        final String ps = "%!PS\n72 700 moveto\nshowpage\n";
        final InputStream in = new ByteArrayInputStream(ps.getBytes(StandardCharsets.UTF_8));
        try {
            psExtractor.getText(in, null);
            fail();
        } catch (final UnsupportedExtractException e) {
            // NOP
        } finally {
            CloseableUtil.closeQuietly(in);
        }
    }

    @Test
    public void test_getText_withNameLiterals() {
        final String ps = "%!PS\n/Helvetica findfont 12 scalefont setfont\n72 700 moveto\n(Test) show\nshowpage\n";
        final InputStream in = new ByteArrayInputStream(ps.getBytes(StandardCharsets.UTF_8));
        final String content = psExtractor.getText(in, null).getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("Test"));
    }

    @Test
    public void test_getText_withDictionary() {
        final String ps = "%!PS\n<< /PageSize [612 792] >> setpagedevice\n72 700 moveto\n(Dict Test) show\nshowpage\n";
        final InputStream in = new ByteArrayInputStream(ps.getBytes(StandardCharsets.UTF_8));
        final String content = psExtractor.getText(in, null).getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("Dict Test"));
    }

    @Test
    public void test_getText_withArray() {
        final String ps = "%!PS\n72 700 moveto [1 0 0 1 0 0] concat\n(Array Test) show\nshowpage\n";
        final InputStream in = new ByteArrayInputStream(ps.getBytes(StandardCharsets.UTF_8));
        final String content = psExtractor.getText(in, null).getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("Array Test"));
    }

    @Test
    public void test_getText_withProcedure() {
        final String ps = "%!PS\n/myproc { 72 700 moveto (Proc Test) show } def\nmyproc\nshowpage\n";
        final InputStream in = new ByteArrayInputStream(ps.getBytes(StandardCharsets.UTF_8));
        final String content = psExtractor.getText(in, null).getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("Proc Test"));
    }

    @Test
    public void test_getText_complexPs() {
        final String ps = "%!PS-Adobe-3.0\n/Courier findfont 12 scalefont setfont\n" + "<< /PageSize [612 792] >> setpagedevice\n"
                + "72 720 moveto (Hello) show\n" + "/myproc { 72 700 moveto (World) show } def\n" + "myproc\nshowpage\n";
        final InputStream in = new ByteArrayInputStream(ps.getBytes(StandardCharsets.UTF_8));
        final String content = psExtractor.getText(in, null).getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("Hello"));
        assertTrue(content.contains("World"));
    }

    @Test
    public void test_getText_delimitersOnly() {
        final String ps = "/ [ ] { } < > << >> )";
        final InputStream in = new ByteArrayInputStream(ps.getBytes(StandardCharsets.UTF_8));
        try {
            psExtractor.getText(in, null);
            fail();
        } catch (final UnsupportedExtractException e) {
            // NOP
        } finally {
            CloseableUtil.closeQuietly(in);
        }
    }

    @Test
    public void test_getText_ashow() {
        final String ps = "%!PS\n72 700 moveto\n0 0 (Hello ashow) ashow\nshowpage\n";
        final InputStream in = new ByteArrayInputStream(ps.getBytes(StandardCharsets.UTF_8));
        final String content = psExtractor.getText(in, null).getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("Hello ashow"));
    }

    @Test
    public void test_getText_widthshow() {
        final String ps = "%!PS\n72 700 moveto\n0 0 32 (Hello widthshow) widthshow\nshowpage\n";
        final InputStream in = new ByteArrayInputStream(ps.getBytes(StandardCharsets.UTF_8));
        final String content = psExtractor.getText(in, null).getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("Hello widthshow"));
    }

    @Test
    public void test_getText_awidthshow() {
        final String ps = "%!PS\n72 700 moveto\n0 0 32 0 0 (Hello awidthshow) awidthshow\nshowpage\n";
        final InputStream in = new ByteArrayInputStream(ps.getBytes(StandardCharsets.UTF_8));
        final String content = psExtractor.getText(in, null).getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("Hello awidthshow"));
    }

    @Test
    public void test_getText_xshow() {
        final String ps = "%!PS\n72 700 moveto\n(Hello xshow) [10 20 30 40 50 60 70 80 90 100 110] xshow\nshowpage\n";
        final InputStream in = new ByteArrayInputStream(ps.getBytes(StandardCharsets.UTF_8));
        final String content = psExtractor.getText(in, null).getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("Hello xshow"));
    }

    @Test
    public void test_getText_yshow() {
        final String ps = "%!PS\n72 700 moveto\n(Hello yshow) [0 0 0 0 0 0 0 0 0 0 0] yshow\nshowpage\n";
        final InputStream in = new ByteArrayInputStream(ps.getBytes(StandardCharsets.UTF_8));
        final String content = psExtractor.getText(in, null).getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("Hello yshow"));
    }

    @Test
    public void test_getText_xyshow() {
        final String ps =
                "%!PS\n72 700 moveto\n(Hello xyshow) [10 0 20 0 30 0 40 0 50 0 60 0 70 0 80 0 90 0 100 0 110 0] xyshow\nshowpage\n";
        final InputStream in = new ByteArrayInputStream(ps.getBytes(StandardCharsets.UTF_8));
        final String content = psExtractor.getText(in, null).getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("Hello xyshow"));
    }

    @Test
    public void test_getText_kshow() {
        final String ps = "%!PS\n72 700 moveto\n{} (Hello kshow) kshow\nshowpage\n";
        final InputStream in = new ByteArrayInputStream(ps.getBytes(StandardCharsets.UTF_8));
        final String content = psExtractor.getText(in, null).getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("Hello kshow"));
    }

    @Test
    public void test_getText_exponentialNumbers() {
        final String ps = "%!PS\n72 700 moveto\n(Hello exp) [1e10 1.5E-3 6.023E23 2e1 3.0e+2] xshow\nshowpage\n";
        final InputStream in = new ByteArrayInputStream(ps.getBytes(StandardCharsets.UTF_8));
        final String content = psExtractor.getText(in, null).getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("Hello exp"));
    }

    @Test
    public void test_getText_incompleteLessThan() {
        final String ps = "%!PS\n<";
        final InputStream in = new ByteArrayInputStream(ps.getBytes(StandardCharsets.UTF_8));
        try {
            psExtractor.getText(in, null);
            fail();
        } catch (final UnsupportedExtractException e) {
            // NOP
        } finally {
            CloseableUtil.closeQuietly(in);
        }
    }

    @Test
    public void test_getText_truncatesAtMaxTextLength() {
        // A pathological/oversized PostScript stream must be bounded rather than read
        // entirely into memory. Build a stream far larger than a small cap and verify the
        // extractor stops well short of consuming/decoding the whole thing.
        psExtractor.setMaxTextLength(200);
        final StringBuilder ps = new StringBuilder("%!PS\n72 700 moveto\n");
        for (int i = 0; i < 100_000; i++) {
            ps.append("(Hello World ").append(i).append(") show\n");
        }
        ps.append("showpage\n");
        final InputStream in = new ByteArrayInputStream(ps.toString().getBytes(StandardCharsets.UTF_8));
        final ExtractData extractData = psExtractor.getText(in, null);
        CloseableUtil.closeQuietly(in);

        // The raw (pre-parse) character count fed into extractText is capped at 200 chars,
        // so the resulting extracted text must be far smaller than the ~2MB source.
        assertTrue(extractData.getContent().length() < 200);
        final String[] truncated = extractData.getValues("truncated");
        assertNotNull(truncated);
        assertEquals("true", truncated[0]);
        final String[] maxLen = extractData.getValues("maxTextLength");
        assertNotNull(maxLen);
        assertEquals("200", maxLen[0]);
    }

    @Test
    public void test_getText_maxTextLengthDoesNotAffectNormalInput() {
        // Default maxTextLength (unlimited) must not change output for a normal-sized file.
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/test.ps");
        final ExtractData extractData = psExtractor.getText(in, null);
        CloseableUtil.closeQuietly(in);
        assertTrue(extractData.getContent().contains("Hello World"));
        assertTrue(extractData.getContent().contains("test of PostScript"));
        assertNull(extractData.getValues("truncated"));
    }

    @Test
    public void test_getText_maxTextLength_exceedsCapButNoShowTextFound() {
        // When truncation lands before any show-family operator, the (now-shorter) content
        // still yields no extractable text and must throw the same exception as an empty
        // document, not silently succeed with a different result shape.
        psExtractor.setMaxTextLength(5);
        final String ps = "%!PS\n72 700 moveto\n(Hello World) show\nshowpage\n";
        final InputStream in = new ByteArrayInputStream(ps.getBytes(StandardCharsets.UTF_8));
        try {
            psExtractor.getText(in, null);
            fail();
        } catch (final UnsupportedExtractException e) {
            // NOP
        } finally {
            CloseableUtil.closeQuietly(in);
        }
    }

    @Test
    public void test_getText_pdfShowOperators() {
        final String ps = "%!PS\nBT\n[(Lo)-0.98(r)6.0(e)-1.01(m i)2.99(p)5.01(s)2.01(u)7.01(m.)]TJ\n(Second line)Tj\nET\n";
        assertEquals("Lorem ipsum. Second line", getContent(ps));
    }

    @Test
    public void test_getText_tjUsesOnlyTheLastArray() {
        final String ps = "%!PS\n(before) [1 0 0 1 0 0] [(in)-10(side)] TJ\n[(next)] TJ\n";
        assertEquals("inside next", getContent(ps));
    }

    @Test
    public void test_getText_tjDropsControlCharacters() {
        // Glyph ids of an embedded subset font are not text.
        final String ps = "%!PS\n(Text)Tj\n<0800010203040501>Tj\n[<0F0607090A0B0C0D>] TJ\n(More)Tj\n";
        assertEquals("Text More", getContent(ps));
    }

    @Test
    public void test_getText_pdfQuoteOperator() {
        // ' moves to the next line and shows the string: every line after the first is written this way.
        final String ps = "%!PS\nBT\n(first)Tj\n40 TL\n(second line)'\n(third)'\nET\n";
        assertEquals("first second line third", getContent(ps));
    }

    @Test
    public void test_getText_pdfQuoteOperatorOnly() {
        assertEquals("only", getContent("%!PS\n(only)'\n"));
    }

    @Test
    public void test_getText_pdfDoubleQuoteOperator() {
        // " takes the word spacing and the character spacing before the string.
        final String ps = "%!PS\nBT\n(first)Tj\n1 2 (second line)\"\n0.5 0 (third)\"\nET\n";
        assertEquals("first second line third", getContent(ps));
    }

    @Test
    public void test_getText_quoteOperatorsDropControlCharacters() {
        final String ps = "%!PS\n(Text)'\n<0800010203040501>'\n1 2 <0F0607090A0B0C0D>\"\n(More)\"\n";
        assertEquals("Text More", getContent(ps));
    }

    @Test
    public void test_getText_quoteOperatorsDefinedInProlog() {
        // The prolog of ps2write defines ' and " as procedures; only their use on a page shows text.
        final String ps = "%!PS-Adobe-3.0\n%%BeginProlog\n" //
                + "/'{//T* exec//ShowText exec//ShowTextEnd exec}bind def\n" //
                + "/\"{3 2 roll//Tw exec exch//Tc exec//' exec}bind def\n%%EndProlog\n" //
                + "5 0 obj\n<</Length 80>>stream\nq BT\n(line one)Tj\n40 TL\n(line two)'\n1 2 (line three)\"\nET Q\nendstream\nendobj\n";
        assertEquals("line one line two line three", getContent(ps));
    }

    @Test
    public void test_getText_skipsInlineImageData() {
        final String ps = "%!PS\n" + "BI\n/IM true\n/W 8\n/H 8\n/BPC 1\n/F[/A85\n/CCF]\n" //
                + "ID\n-D7(mh9%QaVo(-l\n[<{%o6X#jr~>\nEI\n" //
                + "(After image) show\n";
        assertEquals("After image", getContent(ps));
    }

    @Test
    public void test_getText_skipsFilteredStream() {
        final String ps = "%!PS\n" + "26 0 obj\n<</Filter[/ASCII85Decode\n/LZWDecode]\n/DecodeParms<</EarlyChange 0>>/Length 30>>stream\n" //
                + "J,f(Ql#%Ttr(J,fS<b~>\nendstream\nendobj\n" //
                + "(After stream) show\n";
        assertEquals("After stream", getContent(ps));
    }

    @Test
    public void test_getText_ps2writeStylePage() {
        final String ps = "%!PS-Adobe-3.0\n%%Creator: ps2write\n%%BeginProlog\n" //
                + "/Tj{//ShowText exec}bind def\n/BI{<<}bind def\n/ID{>>}bind def\n%%EndProlog\n" //
                + "7 0 obj\n<</Length 40>>stream\nBI\n/F[/A85\n/CCF]\nID\n(9jqo^BlbD-%~>\nEI\nendstream\nendobj\n" //
                + "8 0 obj\n<</Filter/ASCII85Decode/Length 20>>stream\n9jqo(^Blb%~>\nendstream\nendobj\n" //
                + "5 0 obj\n<</Length 80>>stream\nq BT\n/R8 10.5 Tf\n[(Page)-250.5( text)]TJ\n(here)Tj\nET Q\nendstream\nendobj\n" //
                + "%%EOF\n";
        assertEquals("Page text here", getContent(ps));
    }

    @Test
    public void test_getText_keywordsInStringsAreNotSkipped() {
        final String ps = "%!PS\n/Filter (BI /A85 ID ~> obj >>stream\nendstream) show (next) show\n";
        assertEquals("BI /A85 ID ~> obj >>stream\nendstream next", getContent(ps));
    }

    @Test
    public void test_getText_streamAndIdAsProcedureNames() {
        final String ps = "%!PS\n/ID { } def\n/stream { } def\nID\n(one) show\nstream\n(two) show\n~>\n(three) show\nendstream\n";
        assertEquals("one two three", getContent(ps));
    }

    @Test
    public void test_getText_streamNotFollowingDictionaryIsNotSkipped() {
        final String ps = "%!PS\n/Filter { } def\nstream\n(one) show\nendstream\n";
        assertEquals("one", getContent(ps));
    }

    @Test
    public void test_getText_unfilteredStreamAfterFilteredObject() {
        final String ps = "%!PS\n1 0 obj\n<</Filter/FlateDecode>>\nendobj\n2 0 obj\n<<>>stream\n(one)Tj\nendstream\n";
        assertEquals("one", getContent(ps));
    }

    @Test
    public void test_getText_inlineImageWithoutAscii85IsNotSkipped() {
        final String ps = "%!PS\nBI /W 1 ID x EI\n(one) show\nBI /F/A85 ID abc~> EI\n(two) show\n";
        assertEquals("one two", getContent(ps));
    }

    @Test
    public void test_getText_unterminatedBinaryData() {
        // Without a terminator nothing is skipped.
        assertEquals("one two", getContent("%!PS\nBI /F/A85 ID\n(one) show\n<</Filter/LZWDecode>>stream\n(two) show\n"));
    }

    @Test
    @Timeout(10)
    public void test_getText_manyUnterminatedBinaryData() {
        final String ps = "%!PS\n" + "BI /A85 ID\n<</Filter/X>>stream\n".repeat(100_000) + "(end) show\n";
        assertEquals("end", getContent(ps));
    }

    @Test
    public void test_getText_truncatedInsideBinaryData() {
        psExtractor.setMaxTextLength(60);
        final String ps = "%!PS\n(head) show\nBI /F/A85 ID\n" + "(".repeat(100) + "~> EI\n(tail) show\n";
        assertEquals("head", getContent(ps));
    }

    private String getContent(final String ps) {
        return psExtractor.getText(new ByteArrayInputStream(ps.getBytes(StandardCharsets.UTF_8)), null).getContent();
    }
}
