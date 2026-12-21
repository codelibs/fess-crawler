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
package org.codelibs.fess.crawler.util;

import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;

import org.dbflute.utflute.core.PlainTestCase;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class FileNameUtilTest extends PlainTestCase {

    private static final String PDF_JA = "\u65e5\u672c\u8a9e.pdf";

    // UTF-8 bytes of hiragana contain 0x81, which reaches the string as a C1 control character
    private static final String HIRAGANA = "\u3042\u3044\u3046.txt";

    /** The header value as HttpClient 4 and 5 read it from the wire: one byte per character. */
    private static String latin1(final String value) {
        return new String(value.getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1);
    }

    /** The header value as Chromium reads it from the wire: Windows-1252, keeping the undefined bytes. */
    private static String windows1252(final String value) throws UnsupportedEncodingException {
        final StringBuilder buf = new StringBuilder();
        for (final byte b : value.getBytes(StandardCharsets.UTF_8)) {
            final int c = b & 0xff;
            if (c == 0x81 || c == 0x8d || c == 0x8f || c == 0x90 || c == 0x9d) {
                buf.append((char) c);
            } else {
                buf.append(new String(new byte[] { b }, "windows-1252"));
            }
        }
        return buf.toString();
    }

    private static String declared(final String headerValue) {
        return FileNameUtil.getFileNameFromContentDisposition(headerValue);
    }

    private static String attachment(final String fileName) {
        return declared("attachment; filename=\"" + fileName + "\"");
    }

    @Test
    public void test_getFileNameFromContentDisposition() {
        assertEquals("report.pdf", declared("attachment; filename=report.pdf"));
        assertEquals("Annual Report.pdf", declared("attachment; filename=\"Annual Report.pdf\""));
        assertEquals("Annual Report.pdf", declared("attachment; filename=Annual Report.pdf"));
        assertEquals("report.pdf", declared("attachment; filename=\"report.pdf\";"));
        assertEquals("a \"b\".pdf", declared("attachment; filename=\"a \\\"b\\\".pdf\""));
        assertEquals("a;b,c.pdf", declared("attachment; filename=\"a;b,c.pdf\""));
        assertEquals("report.pdf", declared("attachment; FileName=report.pdf; size=10"));
        assertEquals("page.html", declared("inline; filename=page.html"));
    }

    @Test
    public void test_getFileNameFromContentDisposition_directory() {
        assertEquals("report.pdf", attachment("../folder/report.pdf"));
        assertEquals("report.pdf", attachment("C:\\dir\\report.pdf"));
    }

    @Test
    public void test_getFileNameFromContentDisposition_none() {
        assertNull(declared(null));
        assertNull(declared(""));
        assertNull(declared("attachment"));
        assertNull(declared("filename=report.pdf"));
        assertNull(declared("attachment; filename=Report, final.pdf"));
        assertNull(attachment("  "));
        assertNull(attachment("."));
        assertNull(attachment(".."));
        assertNull(attachment("dir/"));
        assertNull(attachment("a\u0001.pdf"));
    }

    @Test
    public void test_getFileNameFromContentDisposition_extended() {
        assertEquals("\u65e5.pdf", declared("attachment; filename=a.pdf; filename*=UTF-8''%E6%97%A5.pdf"));
        assertEquals("\u65e5.pdf", declared("attachment; filename*=utf-8'ja'%E6%97%A5.pdf"));
        assertEquals("a+b c.pdf", declared("attachment; filename*=UTF-8''a+b%20c.pdf"));
        assertEquals("report.pdf", declared("attachment; filename*=UTF-8''bad%ZZ; filename=report.pdf"));
        assertEquals("report.pdf", declared("attachment; filename*=UTF-8''bad%FF; filename=report.pdf"));
        assertEquals("report.pdf", declared("attachment; filename*=UTF-8''..; filename=report.pdf"));
        assertEquals("report.pdf", declared("attachment; filename*=Shift_JIS''%93%FA.pdf; filename=report.pdf"));
        assertNull(declared("attachment; filename*=UTF-8''bad%0Aname"));
    }

    /** JavaScript's encodeURIComponent and others leave these characters as they are. */
    @Test
    public void test_getFileNameFromContentDisposition_extendedUnescapedPunctuation() {
        assertEquals("report (1).pdf", declared("attachment; filename*=UTF-8''report%20(1).pdf"));
        assertEquals("it's *new*!.pdf", declared("attachment; filename*=UTF-8''it's%20*new*!.pdf"));
    }

    @Test
    public void test_getFileNameFromContentDisposition_rawUtf8() throws Exception {
        for (final String name : new String[] { PDF_JA, HIRAGANA, "R\u00e9sum\u00e9.pdf" }) {
            assertEquals(name, attachment(latin1(name)));
            assertEquals(name, attachment(windows1252(name)));
        }
    }

    @Test
    public void test_getFileNameFromContentDisposition_alreadyDecoded() {
        assertEquals(PDF_JA, attachment(PDF_JA));
    }

    @Test
    public void test_getFileNameFromContentDisposition_otherCharset() throws Exception {
        assertNull(attachment(new String(PDF_JA.getBytes("Windows-31J"), StandardCharsets.ISO_8859_1)));
        assertNull(attachment(new String(PDF_JA.getBytes("EUC-JP"), StandardCharsets.ISO_8859_1)));
        assertNull(attachment("R\u00e9sum\u00e9.pdf"));
        assertNull(attachment("=?UTF-8?B?5pel5pysLnBkZg==?="));
    }

    @Test
    public void test_getFileNameFromContentDisposition_percentEncoded() {
        assertEquals("\u65e5.pdf", attachment("%E6%97%A5.pdf"));
        assertEquals("a+b c.pdf", attachment("a+b%20c.pdf"));
        assertEquals("50%off.pdf", attachment("50%25off.pdf"));
        assertEquals("100%.pdf", attachment("100%.pdf"));
        assertNull(attachment("%93%FA.pdf"));
        assertNull(attachment("a%0Ab.pdf"));
    }

    /** The embedding, override and isolate controls that can make a name look like another one. */
    private static final int[] BIDI_CONTROLS = { 0x202a, 0x202b, 0x202c, 0x202d, 0x202e, 0x2066, 0x2067, 0x2068, 0x2069 };

    private static String percentEncode(final String value) {
        final StringBuilder buf = new StringBuilder();
        for (final byte b : value.getBytes(StandardCharsets.UTF_8)) {
            buf.append(String.format("%%%02X", b & 0xff));
        }
        return buf.toString();
    }

    @Test
    public void test_getFileNameFromContentDisposition_bidiControl() {
        // photo<U+202E>gpj.exe is shown as photoexe.jpg
        final String spoofed = "photo\u202egpj.exe";
        assertEquals("report.pdf", declared("attachment; filename*=UTF-8''" + percentEncode(spoofed) + "; filename=report.pdf"));
        assertEquals("report.pdf", declared("attachment; filename*=UTF-8''photo%E2%80%AEgpj.exe; filename=report.pdf"));
        assertNull(declared("attachment; filename*=UTF-8''photo%E2%80%AEgpj.exe"));
        // filename holds it as a character, as UTF-8 bytes, or percent-encoded
        assertNull(attachment(spoofed));
        assertNull(attachment(latin1(spoofed)));
        assertNull(attachment("photo%E2%80%AEgpj.exe"));
        // both are not taken
        assertNull(declared("attachment; filename*=UTF-8''photo%E2%80%AEgpj.exe; filename=\"photo\u202egpj.exe\""));
    }

    @Test
    public void test_getFileNameFromContentDisposition_everyBidiControl() {
        for (final int c : BIDI_CONTROLS) {
            final String name = "a" + new String(Character.toChars(c)) + "b.pdf";
            final String message = "U+" + Integer.toHexString(c);
            Assertions.assertNull(attachment(name), message);
            Assertions.assertNull(declared("attachment; filename*=UTF-8''" + percentEncode(name)), message);
            Assertions.assertEquals("report.pdf", declared("attachment; filename*=UTF-8''" + percentEncode(name) + "; filename=report.pdf"),
                    message);
        }
    }

    /** The marks that Arabic and Hebrew names hold are not embedding controls. */
    @Test
    public void test_getFileNameFromContentDisposition_bidiMark() {
        for (final int c : new int[] { 0x200e, 0x200f, 0x061c }) {
            final String name = "a" + new String(Character.toChars(c)) + "b.pdf";
            assertEquals(name, attachment(name));
            assertEquals(name, declared("attachment; filename*=UTF-8''" + percentEncode(name)));
        }
        final String arabic = "\u0645\u0644\u0641\u200f.pdf";
        assertEquals(arabic, attachment(arabic));
        assertEquals(arabic, attachment(latin1(arabic)));
        assertEquals(arabic, declared("attachment; filename*=UTF-8''" + percentEncode(arabic)));
        assertEquals(PDF_JA, declared("attachment; filename*=UTF-8''" + percentEncode(PDF_JA)));
    }

    @Test
    public void test_getFileNameFromUrl() {
        assertEquals("report.pdf", FileNameUtil.getFileNameFromUrl("http://example.com/docs/report.pdf", "UTF-8"));
        assertEquals("download", FileNameUtil.getFileNameFromUrl("http://example.com/download?id=123", "UTF-8"));
        assertEquals("a.html", FileNameUtil.getFileNameFromUrl("https://example.com/a.html#sec", "UTF-8"));
        assertEquals("a b c.txt", FileNameUtil.getFileNameFromUrl("http://example.com/a+b%20c.txt", "UTF-8"));
        assertEquals("\u65e5.txt", FileNameUtil.getFileNameFromUrl("http://example.com/%E6%97%A5.txt", "UTF-8"));
        assertEquals("\u65e5.txt", FileNameUtil.getFileNameFromUrl("http://example.com/%93%FA.txt", "Shift_JIS"));
        assertEquals("b.txt", FileNameUtil.getFileNameFromUrl("http://example.com/a%2Fb.txt", "UTF-8"));
        assertEquals("100%.txt", FileNameUtil.getFileNameFromUrl("http://example.com/100%.txt", "UTF-8"));
        assertEquals("example.com", FileNameUtil.getFileNameFromUrl("http://example.com", "UTF-8"));
        assertNull(FileNameUtil.getFileNameFromUrl("http://example.com/dir/", "UTF-8"));
        assertNull(FileNameUtil.getFileNameFromUrl("http://example.com/dir/?x=1", "UTF-8"));
        assertNull(FileNameUtil.getFileNameFromUrl(null, "UTF-8"));
    }

    @Test
    public void test_getFileNameFromPath() {
        assertEquals("c.txt", FileNameUtil.getFileNameFromPath("a/b/c.txt"));
        assertEquals("a+b %41.txt", FileNameUtil.getFileNameFromPath("a+b %41.txt"));
        assertNull(FileNameUtil.getFileNameFromPath("a/b/"));
        assertNull(FileNameUtil.getFileNameFromPath(null));
    }
}
