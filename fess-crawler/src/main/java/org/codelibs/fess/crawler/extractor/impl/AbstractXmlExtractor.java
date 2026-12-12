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
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.Charset;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.commons.io.ByteOrderMark;
import org.apache.commons.io.input.BOMInputStream;
import org.apache.commons.text.translate.AggregateTranslator;
import org.apache.commons.text.translate.CharSequenceTranslator;
import org.apache.commons.text.translate.EntityArrays;
import org.apache.commons.text.translate.LookupTranslator;
import org.apache.commons.text.translate.NumericEntityUnescaper;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.codelibs.core.lang.StringUtil;
import org.codelibs.fess.crawler.Constants;
import org.codelibs.fess.crawler.entity.ExtractData;
import org.codelibs.fess.crawler.exception.CrawlerSystemException;
import org.codelibs.fess.crawler.exception.ExtractException;

/**
 * Abstract base class for XML extractors.
 * Provides common functionality for extracting text content from XML-like documents.
 * It handles encoding detection, HTML entity unescaping, and tag-based content extraction.
 *
 * <p>Features:
 * <ul>
 *   <li>BOM detection for UTF-8, UTF-16 LE/BE, UTF-32 LE/BE, and UTF-7</li>
 *   <li>Reader-based streaming to avoid loading entire documents into memory</li>
 *   <li>Optional {@code maxTextLength} cap to bound heap usage on very large inputs</li>
 *   <li>HTML entity unescaping</li>
 *   <li>Configurable comment-tag suppression</li>
 * </ul>
 */
public abstract class AbstractXmlExtractor extends AbstractExtractor {

    /**
     * Logger for this class.
     */
    protected static final Logger logger = LogManager.getLogger(AbstractXmlExtractor.class);

    /**
     * UTF-7 Byte Order Mark definition.
     * Note: 'UTF-7' is not always provided by the JVM. Reading content declared as UTF-7
     * may fail with {@code UnsupportedEncodingException}.
     */
    protected static final ByteOrderMark BOM_UTF_7 = new ByteOrderMark("UTF-7", 0x2B, 0x2F, 0x76);

    /** Precompiled pattern for collapsing CR/LF characters in {@link #extractString(String)}. */
    private static final Pattern NEWLINE_PATTERN = Pattern.compile("[\\r\\n]");

    /** Precompiled pattern for matching a tag's attribute value in {@link #extractString(String)}. */
    private static final Pattern ATTR_PATTERN = Pattern.compile("\\s[^ ]+=\"([^\"]*)\"");

    /** Precompiled pattern for collapsing whitespace runs in {@link #extractString(String)}. */
    private static final Pattern WHITESPACE_PATTERN = Pattern.compile("\\s+");

    /**
     * HTML4 unescape translator.
     */
    protected static final CharSequenceTranslator UNESCAPE_HTML4 = new AggregateTranslator(
            new LookupTranslator(EntityArrays.BASIC_UNESCAPE), new LookupTranslator(EntityArrays.ISO8859_1_UNESCAPE),
            new LookupTranslator(EntityArrays.HTML40_EXTENDED_UNESCAPE), new NumericEntityUnescaper());

    /**
     * Default character encoding for content extraction.
     */
    protected String encoding = Constants.UTF_8;

    /**
     * The preload size for charset detection.
     */
    protected int preloadSizeForCharset = 2048;

    /**
     * Indicates whether comment tags should be ignored during extraction.
     */
    protected boolean ignoreCommentTag = false;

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
     * Constructs a new AbstractXmlExtractor.
     */
    public AbstractXmlExtractor() {
        // NOP
    }

    /**
     * Returns the pattern used to extract encoding information from content.
     * @return The encoding pattern.
     */
    protected abstract Pattern getEncodingPattern();

    /**
     * Returns the pattern used to identify tags in the content. A tag ends with {@code >}, and the content after the
     * last {@code >} is not searched.
     * @return The tag pattern.
     */
    protected abstract Pattern getTagPattern();

    /**
     * Extracts text from the supplied XML input stream.
     *
     * <p>This method detects the character encoding via a leading BOM (UTF-8,
     * UTF-16 LE/BE, UTF-32 LE/BE, UTF-7) or from the XML declaration, then
     * streams the content through a {@code BufferedReader}. The raw character
     * count is bounded by {@link #maxTextLength} before tag-stripping is applied.
     * When truncation occurs, a WARN-level log message is emitted and the returned
     * {@link ExtractData} carries {@code truncated=true} and
     * {@code maxTextLength=<value>} metadata entries. The supplied {@code in} is
     * closed by this method.
     *
     * @param in the XML input stream; must not be {@code null}
     * @param params optional extraction parameters (may be {@code null})
     * @return the extracted text and optional truncation metadata
     * @throws CrawlerSystemException if {@code in} is {@code null}
     * @throws ExtractException if reading or decoding fails
     */
    @Override
    public ExtractData getText(final InputStream in, final Map<String, String> params) {
        if (in == null) {
            throw new CrawlerSystemException("XML input stream is null. Cannot extract text from null input.");
        }
        try {
            final BufferedInputStream bis = new BufferedInputStream(in);
            final String enc = getEncoding(bis);
            // Strip any BOM bytes from the actual stream (the encoding lookup above
            // resets the underlying buffer, so the BOM is still present here).
            try (BOMInputStream bomStripped = BOMInputStream.builder()
                    .setInputStream(bis)
                    .setInclude(false)
                    .setByteOrderMarks(ByteOrderMark.UTF_8, ByteOrderMark.UTF_16LE, ByteOrderMark.UTF_16BE, ByteOrderMark.UTF_32LE,
                            ByteOrderMark.UTF_32BE, BOM_UTF_7)
                    .get()) {
                final TextReadResult result = readAsString(bomStripped, enc);
                final String content = preprocessContent(result.content);
                final ExtractData extractData = createExtractData(content);
                if (result.truncated) {
                    extractData.putValue("truncated", "true");
                    extractData.putValue("maxTextLength", Long.toString(maxTextLength));
                }
                return extractData;
            }
        } catch (final Exception e) {
            throw new ExtractException(e);
        }
    }

    /**
     * Streams the supplied input into a string using the given charset, or the one that extends it, such as windows-31j for
     * Shift_JIS. The total number of characters appended is bounded by {@link #maxTextLength}.
     *
     * @param in the input stream
     * @param charset the charset name
     * @return a {@link TextReadResult} containing the decoded content and whether truncation occurred
     * @throws IOException if reading fails
     */
    protected TextReadResult readAsString(final InputStream in, final String charset) throws IOException {
        try (Reader reader = new InputStreamReader(in, TikaExtractor.decodeAs(charset))) {
            return readWithLimit(reader, maxTextLength);
        }
    }

    /**
     * Converts the decoded document before it is passed to {@link #createExtractData(String)}. This implementation
     * replaces HTML entity references with their characters.
     *
     * @param content The decoded document.
     * @return The converted document.
     */
    protected String preprocessContent(final String content) {
        return UNESCAPE_HTML4.translate(content);
    }

    /**
     * Creates an ExtractData object from the extracted content.
     * @param content The extracted content.
     * @return The ExtractData object.
     */
    protected ExtractData createExtractData(final String content) {
        return new ExtractData(extractString(content));
    }

    /**
     * Detects the encoding of the input stream.
     * @param bis The buffered input stream.
     * @return The detected encoding.
     */
    protected String getEncoding(final BufferedInputStream bis) {
        final byte[] b = new byte[preloadSizeForCharset];
        boolean undeclared = false;
        try {
            bis.mark(preloadSizeForCharset);
            // The wrapping BOMInputStream is intentionally not closed here so the
            // underlying buffered stream can be reset (see finally) and reused by getText.
            @SuppressWarnings("resource")
            final BOMInputStream bomIn = BOMInputStream.builder()
                    .setInputStream(bis)
                    .setInclude(false)
                    .setByteOrderMarks(ByteOrderMark.UTF_8, ByteOrderMark.UTF_16BE, ByteOrderMark.UTF_16LE, ByteOrderMark.UTF_32BE,
                            ByteOrderMark.UTF_32LE, BOM_UTF_7)
                    .get();
            if (bomIn.hasBOM()) {
                if (logger.isDebugEnabled()) {
                    logger.debug("BOM: {}", bomIn.getBOMCharsetName());
                }
                return bomIn.getBOMCharsetName();
            }
            final int c = bomIn.read(b);

            if (c == -1) {
                return encoding;
            }

            final String head = new String(b, 0, c, encoding);
            if (StringUtil.isBlank(head)) {
                return encoding;
            }
            final Matcher matcher = getEncodingPattern().matcher(head);
            if (matcher.find()) {
                final String enc = matcher.group(1);
                if (Charset.isSupported(enc)) {
                    return enc;
                }
            }
            undeclared = true;
        } catch (final Exception e) {
            if (logger.isInfoEnabled()) {
                logger.info("Use a default encoding: " + encoding, e);
            }
        } finally {
            try {
                bis.reset();
            } catch (final IOException e) {
                throw new ExtractException(e);
            }
        }

        return undeclared ? detectEncoding(bis) : encoding;
    }

    /**
     * Returns the encoding of the content that has no BOM and no declaration of the encoding. The stream is at
     * the beginning of the content, and it has to be left there. This implementation returns the default encoding.
     * @param bis The buffered input stream.
     * @return The encoding.
     */
    protected String detectEncoding(final BufferedInputStream bis) {
        return encoding;
    }

    /**
     * Extracts text content from the given content by removing tags and processing attributes.
     * @param content The content to extract from.
     * @return The extracted text.
     */
    protected String extractString(final String content) {
        String input = NEWLINE_PATTERN.matcher(content).replaceAll(" ");
        if (ignoreCommentTag) {
            input = removeComments(input);
        } else {
            input = input.replace("<!--", "").replace("-->", "");
        }
        final Matcher matcher = getTagPattern().matcher(input);
        // A tag ends with '>', so the search stops at the last one. Beyond it, every '<' would be tried against all of the
        // remaining input, which takes quadratic time.
        matcher.region(0, input.lastIndexOf('>') + 1);
        final StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            matcher.appendReplacement(sb, replaceTag(matcher.group()).replace("\\", "\\\\").replace("$", "\\$"));
        }
        matcher.appendTail(sb);
        return WHITESPACE_PATTERN.matcher(sb.toString()).replaceAll(" ").trim();
    }

    /**
     * Returns the text that takes the place of a tag in the extracted content. This implementation returns the
     * attribute values of the tag, each followed by a space, so a tag without attributes leaves nothing behind.
     * @param tag The tag.
     * @return The replacement of the tag.
     */
    protected String replaceTag(final String tag) {
        final Matcher attrMatcher = ATTR_PATTERN.matcher(tag);
        final StringBuilder buf = new StringBuilder(100);
        while (attrMatcher.find()) {
            buf.append(attrMatcher.group(1)).append(' ');
        }
        return buf.toString();
    }

    /**
     * Removes what the pattern {@code <!--[^>]+-->} matches: the comments that have some text and no {@code >} within.
     * The pattern itself reads, for each {@code <!--} that is not closed, up to the next {@code >}, which takes quadratic
     * time for many of them.
     */
    private static String removeComments(final String input) {
        final StringBuilder sb = new StringBuilder(input.length());
        int copied = 0;
        int start = input.indexOf("<!--");
        while (start >= 0) {
            final int end = input.indexOf('>', start + 4);
            if (end < 0) {
                break;
            }
            // Only this '>' can close the comment. If it does not, it does not close any later "<!--" before it either,
            // so the search goes on after it.
            if (end - start >= 7 && input.startsWith("--", end - 2)) {
                sb.append(input, copied, start);
                copied = end + 1;
            }
            start = input.indexOf("<!--", end + 1);
        }
        return sb.append(input, copied, input.length()).toString();
    }

    /**
     * Returns the current encoding setting.
     * @return The current encoding.
     */
    public String getEncoding() {
        return encoding;
    }

    /**
     * Sets the encoding for content extraction.
     * @param encoding The encoding to set.
     */
    public void setEncoding(final String encoding) {
        this.encoding = encoding;
    }

    /**
     * Returns the preload size for charset detection.
     * @return The preload size for charset detection.
     */
    public int getPreloadSizeForCharset() {
        return preloadSizeForCharset;
    }

    /**
     * Sets the preload size for charset detection.
     * @param preloadSizeForCharset The preload size for charset detection to set.
     */
    public void setPreloadSizeForCharset(final int preloadSizeForCharset) {
        this.preloadSizeForCharset = preloadSizeForCharset;
    }

    /**
     * Returns whether comment tags are ignored during extraction.
     * @return true if comment tags are ignored, false otherwise.
     */
    public boolean isIgnoreCommentTag() {
        return ignoreCommentTag;
    }

    /**
     * Sets whether to ignore comment tags.
     * @param ignoreCommentTag true to ignore comment tags, false otherwise.
     */
    public void setIgnoreCommentTag(final boolean ignoreCommentTag) {
        this.ignoreCommentTag = ignoreCommentTag;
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
     * unlimited. Values less than or equal to zero explicitly disable the limit.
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

}
