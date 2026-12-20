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

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.codelibs.fess.crawler.Constants;
import org.codelibs.fess.crawler.entity.ExtractData;
import org.codelibs.fess.crawler.exception.ExtractException;
import org.codelibs.fess.crawler.exception.UnsupportedExtractException;

/**
 * Extracts text content from PostScript (.ps) files.
 *
 * <p>
 * This extractor parses PostScript files and extracts text rendered by
 * show-family operators ({@code show}, {@code ashow}, {@code widthshow},
 * {@code awidthshow}, {@code xshow}, {@code yshow},
 * {@code xyshow}, {@code kshow}) and by the PDF-style operators {@code Tj}, {@code TJ},
 * {@code '} and {@code "} found in converter output such as Ghostscript {@code ps2write}.
 * It handles parenthesized string literals with escape sequences and hexadecimal
 * string literals. Control characters are removed from the strings of the PDF-style operators.
 * </p>
 *
 * <p>
 * The following binary data is skipped: ASCII85 encoded inline images
 * ({@code BI ... ID ... ~>}) and the body of a stream whose dictionary has a
 * {@code /Filter} entry. Nothing is skipped if the terminator is missing.
 * </p>
 *
 * <p>
 * Limitations: This extractor does not handle dynamically generated text
 * via loops or procedures, font encoding redefinitions (including glyph ids of
 * embedded fonts), compressed page content streams, or binary-encoded
 * PostScript files.
 * </p>
 *
 * <p>
 * The input stream is decoded via a {@code BufferedReader} (not buffered into a
 * byte array first) and the raw character count is bounded by
 * {@link #maxTextLength}, mirroring the same cap used by {@link TextExtractor}
 * and {@link MarkdownExtractor}. When truncation occurs, a WARN-level log
 * message is emitted and the returned {@link ExtractData} carries
 * {@code truncated=true} and {@code maxTextLength=<value>} metadata entries.
 * The supplied input stream is closed by {@link #getText(InputStream, Map)}.
 * </p>
 */
public class PsExtractor extends AbstractExtractor {

    // PDF-style operators: the string is the last operand (a TJ array is handled separately)
    private static final Set<String> PDF_SHOW_OPERATORS = Set.of("Tj", "'", "\"");

    private static final Set<String> SHOW_OPERATORS =
            Set.of("show", "ashow", "widthshow", "awidthshow", "xshow", "yshow", "xyshow", "kshow", "Tj", "'", "\"");

    /**
     * The encoding for reading PostScript files.
     */
    protected String encoding = Constants.UTF_8;

    /**
     * Maximum number of characters to read from the input. The default is
     * {@link Long#MAX_VALUE}, which is effectively unlimited. Values less than
     * or equal to zero explicitly disable the limit.
     *
     * <p>The limit is measured in Java {@code char} units (UTF-16 code units).
     * At the truncation boundary, an unpaired high surrogate is dropped to avoid
     * leaving an invalid string.
     */
    protected long maxTextLength = Long.MAX_VALUE;

    /**
     * Creates a new PsExtractor instance.
     */
    public PsExtractor() {
        super();
    }

    @Override
    public ExtractData getText(final InputStream in, final Map<String, String> params) {
        validateInputStream(in);
        try {
            final TextReadResult readResult;
            try (Reader reader = new InputStreamReader(in, getEncoding())) {
                readResult = readWithLimit(reader, maxTextLength);
            }
            final String extractedText = extractText(readResult.content);
            if (extractedText.isEmpty()) {
                throw new UnsupportedExtractException("No text found in PostScript content.");
            }
            final ExtractData extractData = new ExtractData(extractedText);
            if (readResult.truncated) {
                extractData.putValue("truncated", "true");
                extractData.putValue("maxTextLength", Long.toString(maxTextLength));
            }
            return extractData;
        } catch (final UnsupportedExtractException e) {
            throw e;
        } catch (final Exception e) {
            throw new ExtractException("Failed to extract text from PostScript content.", e);
        }
    }

    @Override
    public int getWeight() {
        return 10;
    }

    /**
     * Returns the encoding used for reading PostScript files.
     * @return the encoding
     */
    public String getEncoding() {
        return encoding;
    }

    /**
     * Sets the encoding.
     * @param encoding The encoding to set.
     */
    public void setEncoding(final String encoding) {
        this.encoding = encoding;
    }

    /**
     * Returns the maximum number of characters that will be read from the
     * input stream before truncation.
     *
     * @return the maximum text length
     */
    public long getMaxTextLength() {
        return maxTextLength;
    }

    /**
     * Sets the maximum number of characters that will be read from the input
     * stream. The default is {@link Long#MAX_VALUE}, which is effectively
     * unlimited. Values less than or equal to zero explicitly disable the
     * limit.
     *
     * <p>The limit is measured in Java {@code char} units (UTF-16 code units).
     * At the truncation boundary, an unpaired high surrogate is dropped to avoid
     * leaving an invalid string.
     *
     * @param maxTextLength the maximum text length
     */
    public void setMaxTextLength(final long maxTextLength) {
        this.maxTextLength = maxTextLength;
    }

    /**
     * Extracts readable text from the given PostScript content.
     * @param psContent the PostScript content to extract text from
     * @return the extracted text
     */
    protected String extractText(final String psContent) {
        final List<String> collectedTexts = new ArrayList<>();
        final List<String> stack = new ArrayList<>();
        final int len = psContent.length();
        int pos = 0;
        int arrayStart = -1; // stack size at the last '['
        boolean inlineImage = false; // between BI and ID
        boolean ascii85Image = false;
        boolean filteredObject = false; // /Filter seen in the current object
        boolean hasImageEnd = true;
        boolean hasStreamEnd = true;

        while (pos < len) {
            final char ch = psContent.charAt(pos);

            if (ch == '%') {
                // Skip comment until end of line
                pos = skipComment(psContent, pos, len);
            } else if (ch == '(') {
                // Parse parenthesized string literal
                final int[] result = new int[1];
                final String str = parseParenString(psContent, pos, len, result);
                if (str != null) {
                    stack.add(str);
                }
                pos = result[0];
            } else if (ch == '<' && pos + 1 < len && psContent.charAt(pos + 1) != '<') {
                // Parse hexadecimal string literal
                final int[] result = new int[1];
                final String str = parseHexString(psContent, pos, len, result);
                if (str != null) {
                    stack.add(str);
                }
                pos = result[0];
            } else if (isWhitespace(ch)) {
                pos++;
            } else if (ch == '/') {
                // PostScript name literal: skip /name
                pos++;
                final int start = pos;
                while (pos < len && !isDelimiter(psContent.charAt(pos))) {
                    pos++;
                }
                final String name = psContent.substring(start, pos);
                if ("Filter".equals(name)) {
                    filteredObject = true;
                } else if ("A85".equals(name) || "ASCII85Decode".equals(name)) {
                    ascii85Image = true;
                }
            } else if (ch == '<') {
                // Dictionary start '<<' (single '<' is handled by hex string above)
                if (pos + 1 < len && psContent.charAt(pos + 1) == '<') {
                    pos += 2;
                } else {
                    pos++;
                }
            } else if (ch == '>') {
                // Dictionary end '>>' or stray '>'
                if (pos + 1 < len && psContent.charAt(pos + 1) == '>') {
                    pos += 2;
                } else {
                    pos++;
                }
            } else if (ch == '[') {
                arrayStart = stack.size();
                pos++;
            } else if (ch == ']' || ch == '{' || ch == '}' || ch == ')') {
                // Array/procedure delimiters, stray closing paren: skip
                pos++;
            } else {
                // Parse token
                final int start = pos;
                while (pos < len && !isDelimiter(psContent.charAt(pos))) {
                    pos++;
                }
                if (pos == start) {
                    // Unknown delimiter character: skip to prevent infinite loop
                    pos++;
                    continue;
                }
                final String token = psContent.substring(start, pos);

                if ("TJ".equals(token) && arrayStart >= 0) {
                    // The operand is an array: its strings are fragments of one run of text
                    final List<String> array = stack.subList(Math.min(arrayStart, stack.size()), stack.size());
                    addPdfText(collectedTexts, String.join("", array));
                    array.clear();
                    arrayStart = -1;
                } else if (SHOW_OPERATORS.contains(token) && !stack.isEmpty()) {
                    final String text = stack.remove(stack.size() - 1);
                    if (PDF_SHOW_OPERATORS.contains(token)) {
                        addPdfText(collectedTexts, text);
                    } else {
                        collectedTexts.add(text);
                    }
                } else if (!isNumeric(token)) {
                    // Non-string, non-numeric token: clear stack
                    stack.clear();

                    if ("BI".equals(token)) {
                        inlineImage = true;
                        ascii85Image = false;
                    } else if ("ID".equals(token)) {
                        if (inlineImage && ascii85Image && hasImageEnd) {
                            final int end = psContent.indexOf("~>", pos);
                            hasImageEnd = end >= 0;
                            pos = hasImageEnd ? end + 2 : pos;
                        }
                        inlineImage = false;
                    } else if ("obj".equals(token)) {
                        filteredObject = false;
                    } else if ("stream".equals(token)) {
                        if (filteredObject && hasStreamEnd && isStreamStart(psContent, start, pos)) {
                            final int end = psContent.indexOf("endstream", pos);
                            hasStreamEnd = end >= 0;
                            pos = hasStreamEnd ? end : pos;
                        }
                        filteredObject = false;
                    }
                }
            }
        }

        return String.join(" ", collectedTexts);
    }

    private void addPdfText(final List<String> texts, final String str) {
        // Low glyph ids of embedded fonts show up as control characters; other ids are kept as is
        final StringBuilder sb = new StringBuilder(str.length());
        for (int i = 0; i < str.length(); i++) {
            final char ch = str.charAt(i);
            if (!Character.isISOControl(ch)) {
                sb.append(ch);
            }
        }
        if (sb.length() > 0) {
            texts.add(sb.toString());
        }
    }

    // A PDF-style stream keyword follows a dictionary ('>>') and ends its line
    private boolean isStreamStart(final String psContent, final int start, final int end) {
        if (end >= psContent.length() || psContent.charAt(end) != '\r' && psContent.charAt(end) != '\n') {
            return false;
        }
        int i = start - 1;
        while (i >= 0 && isWhitespace(psContent.charAt(i))) {
            i--;
        }
        return i > 0 && psContent.charAt(i) == '>' && psContent.charAt(i - 1) == '>';
    }

    private int skipComment(final String psContent, final int pos, final int len) {
        int i = pos + 1;
        while (i < len && psContent.charAt(i) != '\n' && psContent.charAt(i) != '\r') {
            i++;
        }
        return i;
    }

    private String parseParenString(final String psContent, final int startPos, final int len, final int[] outPos) {
        final StringBuilder sb = new StringBuilder();
        int pos = startPos + 1; // skip opening '('
        int depth = 1;

        while (pos < len && depth > 0) {
            final char ch = psContent.charAt(pos);
            if (ch == '\\') {
                pos++;
                if (pos < len) {
                    final char escaped = psContent.charAt(pos);
                    switch (escaped) {
                    case 'n':
                        sb.append('\n');
                        break;
                    case 'r':
                        sb.append('\r');
                        break;
                    case 't':
                        sb.append('\t');
                        break;
                    case 'b':
                        sb.append('\b');
                        break;
                    case 'f':
                        sb.append('\f');
                        break;
                    case '\\':
                        sb.append('\\');
                        break;
                    case '(':
                        sb.append('(');
                        break;
                    case ')':
                        sb.append(')');
                        break;
                    default:
                        if (escaped >= '0' && escaped <= '7') {
                            // Octal escape
                            int octal = escaped - '0';
                            int count = 1;
                            while (count < 3 && pos + 1 < len && psContent.charAt(pos + 1) >= '0' && psContent.charAt(pos + 1) <= '7') {
                                pos++;
                                octal = octal * 8 + (psContent.charAt(pos) - '0');
                                count++;
                            }
                            sb.append((char) octal);
                        } else if (escaped == '\r') {
                            // Line continuation: \<CR> or \<CR><LF>
                            if (pos + 1 < len && psContent.charAt(pos + 1) == '\n') {
                                pos++;
                            }
                        } else if (escaped == '\n') {
                            // Line continuation: \<LF>
                        } else {
                            sb.append(escaped);
                        }
                        break;
                    }
                }
                pos++;
            } else if (ch == '(') {
                depth++;
                sb.append(ch);
                pos++;
            } else if (ch == ')') {
                depth--;
                if (depth > 0) {
                    sb.append(ch);
                }
                pos++;
            } else {
                sb.append(ch);
                pos++;
            }
        }

        outPos[0] = pos;
        return sb.toString();
    }

    private String parseHexString(final String psContent, final int startPos, final int len, final int[] outPos) {
        final StringBuilder hex = new StringBuilder();
        int pos = startPos + 1; // skip opening '<'

        while (pos < len && psContent.charAt(pos) != '>') {
            final char ch = psContent.charAt(pos);
            if (!isWhitespace(ch)) {
                hex.append(ch);
            }
            pos++;
        }
        if (pos < len) {
            pos++; // skip closing '>'
        }

        outPos[0] = pos;

        final String hexStr = hex.toString();
        // Pad with trailing zero if odd length
        final String paddedHex = hexStr.length() % 2 != 0 ? hexStr + "0" : hexStr;

        final StringBuilder sb = new StringBuilder();
        for (int i = 0; i + 1 < paddedHex.length(); i += 2) {
            try {
                final int value = Integer.parseInt(paddedHex.substring(i, i + 2), 16);
                sb.append((char) value);
            } catch (final NumberFormatException e) {
                // Skip invalid hex pairs
            }
        }
        return sb.toString();
    }

    private boolean isWhitespace(final char ch) {
        return ch == ' ' || ch == '\t' || ch == '\n' || ch == '\r' || ch == '\f' || ch == '\0';
    }

    private boolean isDelimiter(final char ch) {
        return isWhitespace(ch) || ch == '(' || ch == ')' || ch == '<' || ch == '>' || ch == '[' || ch == ']' || ch == '{' || ch == '}'
                || ch == '/' || ch == '%';
    }

    private boolean isNumeric(final String token) {
        if (token.isEmpty()) {
            return false;
        }

        // Radix notation: base#digits (e.g. 16#FF, 8#77, 2#1010)
        final int hashIndex = token.indexOf('#');
        if (hashIndex > 0 && hashIndex < token.length() - 1) {
            for (int j = 0; j < hashIndex; j++) {
                final char c = token.charAt(j);
                if (c < '0' || c > '9') {
                    return false;
                }
            }
            for (int j = hashIndex + 1; j < token.length(); j++) {
                final char c = token.charAt(j);
                if (!((c >= '0' && c <= '9') || (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z'))) {
                    return false;
                }
            }
            return true;
        }

        int i = 0;
        if (token.charAt(0) == '-' || token.charAt(0) == '+') {
            if (token.length() == 1) {
                return false;
            }
            i = 1;
        }
        boolean hasDot = false;
        boolean hasExponent = false;
        for (; i < token.length(); i++) {
            final char ch = token.charAt(i);
            if (ch == '.') {
                if (hasDot || hasExponent) {
                    return false;
                }
                hasDot = true;
            } else if (ch == 'e' || ch == 'E') {
                if (hasExponent || i == 0 || i == token.length() - 1) {
                    return false;
                }
                hasExponent = true;
                // Allow optional sign after exponent
                if (i + 1 < token.length()) {
                    final char next = token.charAt(i + 1);
                    if (next == '+' || next == '-') {
                        i++;
                        if (i == token.length() - 1) {
                            return false;
                        }
                    }
                }
            } else if (ch < '0' || ch > '9') {
                return false;
            }
        }
        return true;
    }
}
