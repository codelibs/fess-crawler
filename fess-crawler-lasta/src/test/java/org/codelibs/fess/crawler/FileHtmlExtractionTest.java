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

import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.codelibs.fess.crawler.builder.RequestDataBuilder;
import org.codelibs.fess.crawler.client.CrawlerClient;
import org.codelibs.fess.crawler.client.CrawlerClientFactory;
import org.codelibs.fess.crawler.entity.ResponseData;
import org.codelibs.fess.crawler.extractor.ExtractorFactory;
import org.dbflute.utflute.lastadi.LastaDiTestCase;
import org.junit.jupiter.api.Test;

/**
 * Tests the text of an HTML file that is read through the file system client and the shipped extractor settings.
 */
public class FileHtmlExtractionTest extends LastaDiTestCase {

    @Override
    protected String prepareConfigFile() {
        return "crawler.xml";
    }

    @Override
    protected boolean isSuppressTestCaseTransaction() {
        return true;
    }

    @Test
    public void test_fileHtml() throws Exception {
        final File file = File.createTempFile("extraction", ".html");
        file.deleteOnExit();
        Files.writeString(file.toPath(),
                "<!DOCTYPE html><html><head><title>t</title></head><body><table><tr><td>alphacell</td><td>betacell</td></tr></table>"
                        + "<script>var scriptword = 1;</script></body></html>",
                StandardCharsets.UTF_8);
        final String url = file.toURI().toString();

        final CrawlerClientFactory clientFactory = getComponent("clientFactory");
        final ExtractorFactory extractorFactory = getComponent("extractorFactory");
        final CrawlerClient client = clientFactory.getClient(url);
        try (ResponseData responseData = client.execute(RequestDataBuilder.newRequestData().get().url(url).build());
                InputStream in = responseData.getResponseBody()) {
            assertEquals("text/html", responseData.getMimeType());
            assertEquals("alphacell betacell", extractorFactory.getExtractor(responseData.getMimeType()).getText(in, null).getContent());
        }
    }
}
