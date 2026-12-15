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
package org.codelibs.fess.crawler;

import java.util.ArrayList;
import java.util.List;

import org.codelibs.fess.crawler.extractor.ExtractorFactory;
import org.codelibs.fess.crawler.helper.MimeTypeHelper;
import org.dbflute.utflute.lastadi.LastaDiTestCase;
import org.junit.jupiter.api.Test;

/**
 * Tests that the shipped extractor settings have an extractor for the images attached to a mail or embedded in a PDF.
 */
public class ImageExtractorMappingTest extends LastaDiTestCase {

    @Override
    protected String prepareConfigFile() {
        return "crawler.xml";
    }

    @Override
    protected boolean isSuppressTestCaseTransaction() {
        return true;
    }

    @Test
    public void test_imageAttachmentsHaveAnExtractor() {
        final MimeTypeHelper mimeTypeHelper = getComponent("mimeTypeHelper");
        final ExtractorFactory extractorFactory = getComponent("extractorFactory");
        // EmlExtractor and PdfExtractor skip a file whose type, told by its name, has no extractor
        final List<String> missing = new ArrayList<>();
        for (final String name : new String[] { "a.bmp", "a.gif", "a.jpg", "a.png", "a.tif", "a.webp" }) {
            final String mimeType = mimeTypeHelper.getContentType(null, name);
            if (extractorFactory.getExtractor(mimeType) == null) {
                missing.add(mimeType);
            }
        }
        assertEquals("[]", missing.toString());
    }
}
