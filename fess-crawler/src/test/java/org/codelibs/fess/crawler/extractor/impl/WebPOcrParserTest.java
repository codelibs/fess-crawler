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

import org.apache.tika.io.TikaInputStream;
import org.dbflute.utflute.core.PlainTestCase;
import org.junit.jupiter.api.Test;

public class WebPOcrParserTest extends PlainTestCase {

    private static final String RESOURCE = "extractor/image/test_ocr.webp";

    @Test
    public void test_decode() throws Exception {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(RESOURCE); TikaInputStream stream = TikaInputStream.get(in)) {
            final var image = new WebPOcrParser().decode(stream);
            assertNotNull(image);
            assertEquals(600, image.getWidth());
            assertEquals(120, image.getHeight());
        }
    }

    @Test
    public void test_decode_tooLarge() throws Exception {
        final WebPOcrParser parser = new WebPOcrParser() {
            @Override
            protected long getMaxPixels() {
                return 600L * 120 - 1;
            }
        };
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(RESOURCE); TikaInputStream stream = TikaInputStream.get(in)) {
            assertNull(parser.decode(stream));
        }
    }

    @Test
    public void test_decode_broken() throws Exception {
        try (TikaInputStream stream = TikaInputStream.get(new ByteArrayInputStream("RIFF....WEBPVP8 not a webp".getBytes()))) {
            assertNull(new WebPOcrParser().decode(stream));
        }
    }
}
