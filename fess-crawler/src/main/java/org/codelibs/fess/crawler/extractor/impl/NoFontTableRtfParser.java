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
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import org.apache.commons.io.input.CloseShieldInputStream;
import org.apache.tika.exception.TikaException;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.parser.ParseContext;
import org.apache.tika.parser.microsoft.rtf.RTFParser;
import org.xml.sax.ContentHandler;
import org.xml.sax.SAXException;

/**
 * Parser for RTF that keeps the beginning of the text of a document without a font table.
 * <p>
 * {@link RTFParser} takes everything up to the font table, or up to a paragraph control word such as {@code \par}, as
 * the header of the document. In a document without a font table, the text before that control word, for example
 * characters written as {@code \}{@code uN} escapes, is taken as part of the header and dropped. This parser inserts
 * {@code \pard}, which ends the header, in front of the first text of such a document. Any other document is passed to
 * {@link RTFParser} unchanged. Register it in place of {@link RTFParser}.
 * </p>
 */
public class NoFontTableRtfParser extends RTFParser {

    private static final long serialVersionUID = 1L;

    /** The number of bytes at the beginning of a document that are searched for its first text. */
    private static final int SCAN_LIMIT = 64 * 1024;

    private static final byte[] HEADER_END = "\\pard ".getBytes(StandardCharsets.US_ASCII);

    /** The control words with which {@link RTFParser} leaves the header by itself. */
    private static final Set<String> HEADER_END_WORDS =
            Set.of("par", "pard", "sect", "sectd", "plain", "ltrch", "rtlch", "htmlrtf", "line");

    /**
     * Creates a new RTF parser.
     */
    public NoFontTableRtfParser() {
        super();
    }

    @Override
    public void parseInline(final InputStream is, final ContentHandler handler, final Metadata metadata, final ParseContext context)
            throws TikaException, IOException, SAXException {
        super.parseInline(endHeaderBeforeText(is), handler, metadata, context);
    }

    /**
     * Returns the document with the end of its header marked in front of the first text, if it has no font table.
     *
     * @param is the RTF document
     * @return a stream of the document, which does not close the given stream
     * @throws IOException if the document cannot be read
     */
    static InputStream endHeaderBeforeText(final InputStream is) throws IOException {
        final byte[] head = is.readNBytes(SCAN_LIMIT);
        final InputStream rest = CloseShieldInputStream.wrap(is);
        final int offset = findTextInHeader(head);
        if (offset < 0) {
            return new SequenceInputStream(new ByteArrayInputStream(head), rest);
        }
        return new SequenceInputStream(Collections.enumeration(List.of(new ByteArrayInputStream(head, 0, offset),
                new ByteArrayInputStream(HEADER_END), new ByteArrayInputStream(head, offset, head.length - offset), rest)));
    }

    // The offset of the first text of the document group that is reached before a font table or the end of the header,
    // or -1.
    private static int findTextInHeader(final byte[] data) {
        int depth = 0;
        int i = 0;
        while (i < data.length) {
            final byte c = data[i];
            if (c == '\\' && i + 1 < data.length) {
                if (data[i + 1] == '\'') {
                    if (depth == 1) {
                        return i;
                    }
                    i += 4;
                } else if (!isLetter(data[i + 1])) {
                    i += 2;
                } else {
                    int end = i + 1;
                    while (end < data.length && isLetter(data[end])) {
                        end++;
                    }
                    final String word = new String(data, i + 1, end - i - 1, StandardCharsets.US_ASCII);
                    if (end < data.length && data[end] == '-') {
                        end++;
                    }
                    final int parameter = end;
                    while (end < data.length && data[end] >= '0' && data[end] <= '9') {
                        end++;
                    }
                    // the data after \bin is not RTF, so the search ends there
                    if ("fonttbl".equals(word) || "bin".equals(word) || depth == 1 && HEADER_END_WORDS.contains(word)) {
                        return -1;
                    }
                    if (depth == 1 && "u".equals(word) && end > parameter) {
                        return i;
                    }
                    i = end < data.length && data[end] == ' ' ? end + 1 : end;
                }
                continue;
            }
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
            } else if (depth == 1 && c != ' ' && c != '\r' && c != '\n' && c != '\t' && c != 0) {
                return i;
            }
            i++;
        }
        return -1;
    }

    private static boolean isLetter(final byte c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z';
    }
}
