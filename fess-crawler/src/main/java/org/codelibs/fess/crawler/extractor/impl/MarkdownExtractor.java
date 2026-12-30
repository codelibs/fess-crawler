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
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.SequenceInputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.apache.commons.io.ByteOrderMark;
import org.apache.commons.io.input.BOMInputStream;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.codelibs.core.lang.StringUtil;
import org.codelibs.fess.crawler.Constants;
import org.codelibs.fess.crawler.entity.ExtractData;
import org.codelibs.fess.crawler.exception.ExtractException;
import org.commonmark.ext.front.matter.YamlFrontMatterExtension;
import org.commonmark.ext.front.matter.YamlFrontMatterVisitor;
import org.commonmark.node.AbstractVisitor;
import org.commonmark.node.Heading;
import org.commonmark.node.Link;
import org.commonmark.node.Node;
import org.commonmark.node.Text;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.text.TextContentRenderer;

/**
 * Extracts text content and metadata from Markdown files.
 * This extractor provides better structured data extraction compared to Tika's generic text extraction.
 *
 * <p>Features:
 * <ul>
 *   <li>YAML front matter metadata extraction</li>
 *   <li>Heading structure extraction</li>
 *   <li>Link URL extraction</li>
 *   <li>Code block content extraction</li>
 *   <li>Clean text conversion from Markdown</li>
 *   <li>Configurable encoding with BOM detection (UTF-8, UTF-16 LE/BE, UTF-32 LE/BE)</li>
 *   <li>Charset detection for a file that is not valid in that encoding, as in {@link TextExtractor}</li>
 *   <li>Reader-based streaming with optional length cap to bound heap usage</li>
 * </ul>
 */
public class MarkdownExtractor extends AbstractExtractor {
    /** Logger instance for this class. */
    private static final Logger logger = LogManager.getLogger(MarkdownExtractor.class);

    /** Default encoding for Markdown files. */
    protected String encoding = Constants.UTF_8;

    /** Whether to extract front matter as metadata. */
    protected boolean extractFrontMatter = true;

    /** Whether to extract headings as metadata. */
    protected boolean extractHeadings = true;

    /** Whether to extract link URLs as metadata. */
    protected boolean extractLinks = false;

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

    /** Markdown parser with extensions. */
    protected Parser parser;

    /** Text content renderer. */
    protected TextContentRenderer textRenderer;

    /** Chooses the charset of a file without a BOM. */
    private final TextExtractor charsetChooser = new TextExtractor();

    /**
     * Constructs a new MarkdownExtractor and initializes the parser.
     */
    public MarkdownExtractor() {
        super();
        initializeParser();
    }

    @Override
    public int getWeight() {
        return 2; // Higher priority than TikaExtractor (weight=1)
    }

    /**
     * Initializes the Markdown parser with extensions.
     */
    protected void initializeParser() {
        final List<org.commonmark.Extension> extensions = Arrays.asList(YamlFrontMatterExtension.create());
        parser = Parser.builder().extensions(extensions).build();
        textRenderer = TextContentRenderer.builder().build();
    }

    /**
     * Extracts text from the supplied Markdown input stream.
     *
     * <p>The stream is decoded using the configured {@link #encoding}, overridden
     * when a BOM (UTF-8, UTF-16 LE/BE, UTF-32 LE/BE) is detected at the start, or
     * when the bytes are not valid in that encoding, in which case the charset is
     * detected from them with the {@code Content-Encoding} parameter as a hint.
     * The raw character count is bounded by {@link #maxTextLength} before Markdown
     * parsing begins. When truncation occurs, a WARN-level log message is emitted
     * and the returned {@link ExtractData} carries {@code truncated=true} and
     * {@code maxTextLength=<value>} metadata entries. The supplied {@code in} is
     * closed by this method.
     *
     * @param in the Markdown input stream; must not be {@code null}
     * @param params optional extraction parameters (may be {@code null})
     * @return the extracted text and metadata
     * @throws org.codelibs.fess.crawler.exception.CrawlerSystemException if {@code in} is {@code null}
     * @throws ExtractException if reading or parsing fails
     */
    @Override
    public ExtractData getText(final InputStream in, final Map<String, String> params) {
        validateInputStream(in);

        try {
            final TextReadResult readResult = readMarkdown(in, params);
            final Node document = parser.parse(readResult.content);

            // Extract plain text
            final String plainText = textRenderer.render(document);

            final ExtractData extractData = new ExtractData(plainText);

            if (readResult.truncated) {
                extractData.putValue("truncated", "true");
                extractData.putValue("maxTextLength", Long.toString(maxTextLength));
            }

            // Extract front matter metadata
            if (extractFrontMatter) {
                extractFrontMatterMetadata(document, extractData);
            }

            // Extract headings
            if (extractHeadings) {
                extractHeadingMetadata(document, extractData);
            }

            // Extract links
            if (extractLinks) {
                extractLinkMetadata(document, extractData);
            }

            return extractData;
        } catch (final Exception e) {
            throw new ExtractException("Failed to extract Markdown content", e);
        }
    }

    /**
     * Reads the entire Markdown source from the supplied input stream, honoring
     * a leading BOM when present and bounding the result by {@link #maxTextLength}.
     *
     * <p>Note: When {@code maxTextLength} truncates the input before the closing
     * YAML front-matter delimiter ({@code ---}), front-matter metadata extraction
     * will silently fail. Set {@code maxTextLength} large enough to contain the
     * front matter.
     *
     * @param in the input stream
     * @param params the extraction parameters (may be {@code null})
     * @return a {@link TextReadResult} containing the decoded Markdown source and whether truncation occurred
     * @throws IOException if reading fails
     */
    protected TextReadResult readMarkdown(final InputStream in, final Map<String, String> params) throws IOException {
        try (BOMInputStream bomIn = BOMInputStream.builder()
                .setInputStream(in)
                .setInclude(false)
                .setByteOrderMarks(ByteOrderMark.UTF_8, ByteOrderMark.UTF_16LE, ByteOrderMark.UTF_16BE, ByteOrderMark.UTF_32LE,
                        ByteOrderMark.UTF_32BE)
                .get()) {
            final String detected = bomIn.getBOMCharsetName();
            InputStream body = bomIn;
            final Charset charset;
            if (detected != null) {
                charset = Charset.forName(detected);
            } else {
                final byte[] probe = bomIn.readNBytes(TextExtractor.PROBE_SIZE);
                body = new SequenceInputStream(new ByteArrayInputStream(probe), bomIn);
                charset = charsetChooser.chooseCharset(probe, Charset.forName(getEncoding()), params);
            }
            try (Reader reader = new InputStreamReader(body, charset)) {
                return readWithLimit(reader, maxTextLength);
            }
        }
    }

    /**
     * Extracts YAML front matter metadata from the document.
     *
     * @param document the parsed Markdown document
     * @param extractData the extract data to populate
     */
    protected void extractFrontMatterMetadata(final Node document, final ExtractData extractData) {
        final YamlFrontMatterVisitor visitor = new YamlFrontMatterVisitor();
        document.accept(visitor);

        final Map<String, List<String>> frontMatter = visitor.getData();
        for (final Map.Entry<String, List<String>> entry : frontMatter.entrySet()) {
            final String key = "frontmatter." + entry.getKey();
            final List<String> values = entry.getValue();
            if (values != null && !values.isEmpty()) {
                extractData.putValues(key, values.toArray(new String[0]));
            }
        }
    }

    /**
     * Extracts heading text from the document.
     *
     * @param document the parsed Markdown document
     * @param extractData the extract data to populate
     */
    protected void extractHeadingMetadata(final Node document, final ExtractData extractData) {
        final List<String> headings = new ArrayList<>();

        document.accept(new AbstractVisitor() {
            @Override
            public void visit(final Heading heading) {
                final StringBuilder headingText = new StringBuilder();
                Node child = heading.getFirstChild();
                while (child != null) {
                    if (child instanceof Text) {
                        headingText.append(((Text) child).getLiteral());
                    }
                    child = child.getNext();
                }
                if (headingText.length() > 0) {
                    headings.add(headingText.toString());
                }
                super.visit(heading);
            }
        });

        if (!headings.isEmpty()) {
            extractData.putValues("headings", headings.toArray(new String[0]));
        }
    }

    /**
     * Extracts link URLs from the document.
     *
     * @param document the parsed Markdown document
     * @param extractData the extract data to populate
     */
    protected void extractLinkMetadata(final Node document, final ExtractData extractData) {
        final List<String> links = new ArrayList<>();

        document.accept(new AbstractVisitor() {
            @Override
            public void visit(final Link link) {
                final String destination = link.getDestination();
                if (StringUtil.isNotBlank(destination)) {
                    links.add(destination);
                }
                super.visit(link);
            }
        });

        if (!links.isEmpty()) {
            extractData.putValues("links", links.toArray(new String[0]));
        }
    }

    /**
     * Gets the encoding for Markdown files.
     *
     * @return the encoding
     */
    public String getEncoding() {
        return encoding;
    }

    /**
     * Sets the encoding for Markdown files.
     *
     * @param encoding the encoding
     */
    public void setEncoding(final String encoding) {
        this.encoding = encoding;
    }

    /**
     * Sets whether to extract front matter as metadata.
     *
     * @param extractFrontMatter true to extract front matter
     */
    public void setExtractFrontMatter(final boolean extractFrontMatter) {
        this.extractFrontMatter = extractFrontMatter;
    }

    /**
     * Sets whether to extract headings as metadata.
     *
     * @param extractHeadings true to extract headings
     */
    public void setExtractHeadings(final boolean extractHeadings) {
        this.extractHeadings = extractHeadings;
    }

    /**
     * Sets whether to extract link URLs as metadata.
     *
     * @param extractLinks true to extract links
     */
    public void setExtractLinks(final boolean extractLinks) {
        this.extractLinks = extractLinks;
    }

    /**
     * Returns the maximum number of characters that will be extracted.
     *
     * @return the maximum text length
     */
    public long getMaxTextLength() {
        return maxTextLength;
    }

    /**
     * Sets the maximum number of characters that will be extracted. The default
     * is {@link Long#MAX_VALUE}, which is effectively unlimited. Values less
     * than or equal to zero explicitly disable the limit.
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
