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
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import javax.imageio.ImageIO;

import org.apache.tika.io.TikaInputStream;
import org.dbflute.utflute.core.PlainTestCase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

public class WebPOcrParserTest extends PlainTestCase {

    private static final String RESOURCE = "extractor/image/test_ocr.webp";

    /** 600 x 120 */
    private static final int PIXELS = 72_000;

    @Test
    public void test_writePng() throws Exception {
        final Path png = Files.createTempFile("webp", ".png");
        try (TikaInputStream stream = TikaInputStream.get(read())) {
            assertTrue(new WebPOcrParser().writePng(stream, png));
            final BufferedImage image = ImageIO.read(png.toFile());
            assertEquals(600, image.getWidth());
            assertEquals(120, image.getHeight());
        } finally {
            Files.delete(png);
        }
    }

    @Test
    public void test_writePng_tooLarge() throws Exception {
        final WebPOcrParser parser = new WebPOcrParser() {
            @Override
            protected long getMaxPixels() {
                return PIXELS - 1;
            }
        };
        assertNotWritten(parser, read());
    }

    @Test
    public void test_writePng_broken() throws Exception {
        assertNotWritten(new WebPOcrParser(), "RIFF....WEBPVP8 not a webp".getBytes());
    }

    @Test
    public void test_writePng_truncated() throws Exception {
        // the size is read from the header and the decode fails, which must give the pixels back
        final byte[] data = read();
        assertNotWritten(new WebPOcrParser(), Arrays.copyOf(data, data.length / 2));
    }

    @Test
    public void test_writePng_waitsForTheImagesDecodedByOtherThreads() throws Exception {
        final byte[] data = read();
        final Path png = Files.createTempFile("webp", ".png");
        // other threads hold all but one pixel less than this image needs
        final int held = (int) WebPOcrParser.MAX_PIXELS - PIXELS + 1;
        WebPOcrParser.DECODING_PIXELS.acquire(held);
        CompletableFuture<Boolean> result = null;
        try {
            result = CompletableFuture.supplyAsync(() -> {
                try (TikaInputStream stream = TikaInputStream.get(data)) {
                    return new WebPOcrParser().writePng(stream, png);
                } catch (final Exception e) {
                    throw new IllegalStateException(e);
                }
            });
            try {
                result.get(1, TimeUnit.SECONDS);
                throw new AssertionError("decoded beyond the pixels that can be decoded at the same time");
            } catch (final TimeoutException e) {
                // waiting
            }
        } finally {
            WebPOcrParser.DECODING_PIXELS.release(held);
        }
        assertTrue(result.get(30, TimeUnit.SECONDS));
        assertEquals((int) WebPOcrParser.MAX_PIXELS, WebPOcrParser.DECODING_PIXELS.availablePermits());
        Files.delete(png);
    }

    @Test
    // fails instead of hanging if the wait cannot be interrupted
    @Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    public void test_writePng_interruptedWhileWaiting() throws Exception {
        final byte[] data = read();
        final Path png = Files.createTempFile("webp", ".png");
        final int held = (int) WebPOcrParser.MAX_PIXELS;
        WebPOcrParser.DECODING_PIXELS.acquire(held);
        try (TikaInputStream stream = TikaInputStream.get(data)) {
            // after the stream, as the classes of Tika cannot be initialized by an interrupted thread
            Thread.currentThread().interrupt();
            assertFalse(new WebPOcrParser().writePng(stream, png));
            assertTrue(Thread.interrupted());
        } finally {
            Thread.interrupted();
            WebPOcrParser.DECODING_PIXELS.release(held);
            Files.delete(png);
        }
    }

    private void assertNotWritten(final WebPOcrParser parser, final byte[] data) throws Exception {
        final Path png = Files.createTempFile("webp", ".png");
        try (TikaInputStream stream = TikaInputStream.get(new ByteArrayInputStream(data))) {
            assertFalse(parser.writePng(stream, png));
            assertEquals((int) WebPOcrParser.MAX_PIXELS, WebPOcrParser.DECODING_PIXELS.availablePermits());
        } finally {
            Files.delete(png);
        }
    }

    private byte[] read() throws Exception {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(RESOURCE)) {
            return in.readAllBytes();
        }
    }
}
