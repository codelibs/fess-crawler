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

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Iterator;
import java.util.Set;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.tika.exception.TikaConfigException;
import org.apache.tika.exception.TikaException;
import org.apache.tika.io.TemporaryResources;
import org.apache.tika.io.TikaInputStream;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.mime.MediaType;
import org.apache.tika.parser.ParseContext;
import org.apache.tika.parser.Parser;
import org.apache.tika.parser.image.WebPParser;
import org.apache.tika.parser.ocr.TesseractOCRConfig;
import org.apache.tika.parser.ocr.TesseractOCRParser;
import org.xml.sax.ContentHandler;
import org.xml.sax.SAXException;

/**
 * Parser for WebP images that also runs Tesseract OCR on them.
 * <p>
 * Tika hands an image to the OCR parser only from {@code ImageParser} and the other parsers that run the OCR enrichers
 * after their own parsing. {@link WebPParser} is not one of them, so a WebP image is never OCR'd. This parser parses the
 * metadata with {@link WebPParser}, then decodes the image and passes it to {@link TesseractOCRParser} unless
 * {@link TesseractOCRConfig#isSkipOcr()} is set in the {@link ParseContext}. Register it in place of {@link WebPParser}.
 * </p>
 * <p>
 * Since Tika 4.3 the OCR parser refuses an image whose format is not on its own list, and WebP is not on it, so the image
 * is decoded here (TwelveMonkeys ImageIO WebP plugin, no native library) and handed over as a PNG. An image of more than
 * {@value #MAX_PIXELS} pixels, or one that cannot be decoded, is not OCR'd and keeps its metadata.
 * </p>
 */
public class WebPOcrParser implements Parser {

    private static final long serialVersionUID = 1L;

    private static final Logger logger = LogManager.getLogger(WebPOcrParser.class);

    /** The largest image to decode (about 64 MB; a WebP of a few bytes can declare 16383 x 16383 pixels). */
    protected static final long MAX_PIXELS = 16_000_000L;

    private static final Set<MediaType> SUPPORTED_TYPES = Collections.singleton(MediaType.image("webp"));

    /** Parser that reads the metadata of the image. */
    private final WebPParser webPParser = new WebPParser();

    /** Parser that runs OCR on the image. */
    private final TesseractOCRParser ocrParser;

    /**
     * Creates a parser that uses the Tesseract command found in the PATH.
     *
     * @throws TikaConfigException if the OCR parser cannot be created
     */
    public WebPOcrParser() throws TikaConfigException {
        ocrParser = new TesseractOCRParser();
    }

    @Override
    public Set<MediaType> getSupportedTypes(final ParseContext context) {
        return SUPPORTED_TYPES;
    }

    @Override
    public void parse(final TikaInputStream stream, final ContentHandler handler, final Metadata metadata, final ParseContext context)
            throws IOException, SAXException, TikaException {
        webPParser.parse(stream, handler, metadata, context);
        final TesseractOCRConfig config = context.get(TesseractOCRConfig.class);
        if (config != null && config.isSkipOcr() || !ocrParser.hasTesseract()) {
            return;
        }
        stream.rewind();
        final BufferedImage image = decode(stream);
        if (image == null) {
            return;
        }
        // TesseractOCRParser#parse(Image, ...) writes the PNG of an empty image, so the PNG is written here.
        try (TemporaryResources tmp = new TemporaryResources()) {
            final Path png = tmp.createTempFile(".png");
            ImageIO.write(image, "png", png.toFile());
            try (TikaInputStream pngStream = TikaInputStream.get(png)) {
                ocrParser.parse(pngStream, handler, metadata, context);
            }
        }
    }

    /**
     * Returns the largest number of pixels of an image to decode.
     *
     * @return the number of pixels
     */
    protected long getMaxPixels() {
        return MAX_PIXELS;
    }

    /**
     * Decodes the image.
     *
     * @param stream the WebP image
     * @return the image, or null if it is too large or cannot be decoded
     */
    protected BufferedImage decode(final TikaInputStream stream) {
        try (ImageInputStream in = ImageIO.createImageInputStream(stream)) {
            final Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) {
                logger.warn("No reader for the WebP image, skipped the OCR.");
                return null;
            }
            final ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                final long pixels = (long) reader.getWidth(0) * reader.getHeight(0);
                if (pixels > getMaxPixels()) {
                    logger.warn("The WebP image is too large for the OCR, skipped: pixels={}", pixels);
                    return null;
                }
                return reader.read(0);
            } finally {
                reader.dispose();
            }
        } catch (final IOException | RuntimeException e) {
            logger.warn("Failed to decode the WebP image, skipped the OCR: reason={}", e.toString());
            return null;
        }
    }
}
