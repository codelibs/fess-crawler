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
import java.util.concurrent.Semaphore;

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
 * <p>
 * Decoding takes more heap than the image: a 16,000,000 pixel image has a raster of 46 MB and needs about 60 MB to be
 * decoded, and about 120 MB with an alpha channel. All instances together therefore decode at most {@value #MAX_PIXELS}
 * pixels at a time, and the image is out of scope before the OCR runs, so a thread that waits for Tesseract does not
 * keep it. Without both, a few crawler threads that read large WebP images run the heap out. A thread waits for its
 * turn to decode, so a decode that never returns would also stop the other WebP images until the thread is interrupted.
 * </p>
 */
public class WebPOcrParser implements Parser {

    private static final long serialVersionUID = 1L;

    private static final Logger logger = LogManager.getLogger(WebPOcrParser.class);

    /** The largest image to decode (about 64 MB; a WebP of a few bytes can declare 16383 x 16383 pixels). */
    protected static final long MAX_PIXELS = 16_000_000L;

    /** The pixels that can be decoded at the same time. It is fair, so a large image is not passed over by small ones. */
    static final Semaphore DECODING_PIXELS = new Semaphore((int) MAX_PIXELS, true);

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
        // TesseractOCRParser#parse(Image, ...) writes the PNG of an empty image, so the PNG is written here.
        try (TemporaryResources tmp = new TemporaryResources()) {
            final Path png = tmp.createTempFile(".png");
            if (!writePng(stream, png)) {
                return;
            }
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
     * Decodes the image and writes it as a PNG. The decoded image is not referred to once this returns, and the call
     * waits while other threads decode as many pixels as can be decoded at the same time.
     *
     * @param stream the WebP image
     * @param png the file to write the PNG to
     * @return false if nothing was written because the image is too large or cannot be converted
     */
    protected boolean writePng(final TikaInputStream stream, final Path png) {
        try (ImageInputStream in = ImageIO.createImageInputStream(stream)) {
            final Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) {
                logger.warn("No reader for the WebP image, skipped the OCR.");
                return false;
            }
            final ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                final long pixels = (long) reader.getWidth(0) * reader.getHeight(0);
                if (pixels > getMaxPixels()) {
                    logger.warn("The WebP image is too large for the OCR, skipped: pixels={}", pixels);
                    return false;
                }
                final int permits = (int) Math.min(pixels, MAX_PIXELS);
                DECODING_PIXELS.acquire(permits);
                try {
                    final BufferedImage image = reader.read(0);
                    ImageIO.write(image, "png", png.toFile());
                    return true;
                } finally {
                    DECODING_PIXELS.release(permits);
                }
            } finally {
                reader.dispose();
            }
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
            logger.warn("Interrupted while waiting to decode the WebP image, skipped the OCR.");
            return false;
        } catch (final IOException | RuntimeException e) {
            logger.warn("Failed to convert the WebP image for the OCR, skipped: reason={}", e.toString());
            return false;
        }
    }
}
