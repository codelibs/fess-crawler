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
package org.codelibs.fess.crawler.client.gcs;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.codelibs.fess.crawler.builder.RequestDataBuilder;
import org.codelibs.fess.crawler.container.StandardCrawlerContainer;
import org.codelibs.fess.crawler.entity.ResponseData;
import org.codelibs.fess.crawler.helper.impl.MimeTypeHelperImpl;
import org.dbflute.utflute.core.PlainTestCase;
import org.junit.jupiter.api.Test;

import com.google.cloud.storage.Blob;
import com.google.cloud.storage.BlobId;
import com.google.cloud.storage.Storage;

public class GcsClientFileNameTest extends PlainTestCase {

    private ResponseData head(final String objectName, final String contentDisposition) {
        final StandardCrawlerContainer container = new StandardCrawlerContainer()//
                .singleton("mimeTypeHelper", MimeTypeHelperImpl.class)//
                .singleton("gcsClient", GcsClient.class);
        final GcsClient client = container.getComponent("gcsClient");
        client.storage = mock(Storage.class);
        client.isInit = true;
        final Blob blob = mock(Blob.class);
        when(blob.getName()).thenReturn(objectName);
        when(blob.getSize()).thenReturn(3L);
        when(blob.getContentDisposition()).thenReturn(contentDisposition);
        when(client.storage.get(BlobId.of("bucket", objectName))).thenReturn(blob);
        return client.execute(RequestDataBuilder.newRequestData().head().url("gcs://bucket/" + objectName).build());
    }

    @Test
    public void test_fileName() throws Exception {
        try (final ResponseData response = head("dir/a+b %41.txt", null)) {
            assertEquals("a+b %41.txt", response.getFileName());
        }
    }

    @Test
    public void test_fileName_contentDisposition() throws Exception {
        try (final ResponseData response = head("dir/object", "attachment; filename=\"report.pdf\"")) {
            assertEquals("report.pdf", response.getFileName());
        }
    }
}
