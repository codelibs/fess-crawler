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
package org.codelibs.fess.crawler.client.s3;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;

import org.codelibs.fess.crawler.Constants;
import org.codelibs.fess.crawler.container.StandardCrawlerContainer;
import org.codelibs.fess.crawler.entity.ResponseData;
import org.codelibs.fess.crawler.helper.impl.MimeTypeHelperImpl;
import org.dbflute.utflute.core.PlainTestCase;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.http.Abortable;
import software.amazon.awssdk.http.AbortableInputStream;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.GetObjectTaggingRequest;
import software.amazon.awssdk.services.s3.model.GetObjectTaggingResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;

/** Tests response stream cleanup when S3 objects are downloaded to temporary files. */
public class S3ClientDownloadTest extends PlainTestCase {

    @Test
    public void test_downloadToTempFile_closesResponseStream() throws IOException {
        final byte[] content = { 1, 2, 3 };
        final InputStream source = spy(new ByteArrayInputStream(content));
        final Abortable abortable = mock(Abortable.class);
        final S3Client client = newS3Client(source, abortable, content.length);

        try (final ResponseData response = client.doGet("s3://bucket/object"); final InputStream body = response.getResponseBody()) {
            assertEquals(Constants.OK_STATUS_CODE, response.getHttpStatusCode());
            verify(source).close();
            verify(abortable, never()).abort();
            assertArrayEquals(content, body.readAllBytes());
        }
    }

    @Test
    public void test_downloadToTempFile_abortsResponseStreamOnReadFailure() throws IOException {
        final InputStream source = mock(InputStream.class);
        when(source.read(any(byte[].class), anyInt(), anyInt())).thenReturn(1).thenThrow(new IOException("S3 read failed"));
        final Abortable abortable = mock(Abortable.class);
        final S3Client client = newS3Client(source, abortable, 3);

        try (final ResponseData response = client.doGet("s3://bucket/object")) {
            assertEquals(Constants.SERVER_ERROR_STATUS_CODE, response.getHttpStatusCode());
            assertNull(response.getResponseBody());
            final InOrder cleanup = inOrder(abortable, source);
            cleanup.verify(abortable).abort();
            cleanup.verify(source, atLeastOnce()).close();
        }
    }

    @Test
    public void test_fileName() throws IOException {
        final byte[] content = { 1, 2, 3 };
        final S3Client client = newS3Client(new ByteArrayInputStream(content), mock(Abortable.class), content.length);
        try (final ResponseData response = client.doGet("s3://bucket/dir/a+b %41.txt")) {
            assertEquals("a+b %41.txt", response.getFileName());
        }
    }

    @Test
    public void test_fileName_contentDisposition() throws IOException {
        final byte[] content = { 1, 2, 3 };
        final S3Client client = newS3Client(new ByteArrayInputStream(content), mock(Abortable.class), content.length);
        when(client.awsS3Client.headObject(any(HeadObjectRequest.class))).thenReturn(HeadObjectResponse.builder()
                .contentLength((long) content.length)
                .contentType("application/octet-stream")
                .contentDisposition("attachment; filename=\"report.pdf\"")
                .build());
        try (final ResponseData response = client.doGet("s3://bucket/dir/object")) {
            assertEquals("report.pdf", response.getFileName());
        }
    }

    private S3Client newS3Client(final InputStream source, final Abortable abortable, final long contentLength) {
        final StandardCrawlerContainer container = new StandardCrawlerContainer()//
                .singleton("mimeTypeHelper", MimeTypeHelperImpl.class)//
                .singleton("s3Client", S3Client.class);
        final S3Client client = container.getComponent("s3Client");
        client.awsS3Client = mock(software.amazon.awssdk.services.s3.S3Client.class);
        client.isInit = true;
        client.setMaxCachedContentSize(0);
        when(client.awsS3Client.headObject(any(HeadObjectRequest.class)))
                .thenReturn(HeadObjectResponse.builder().contentLength(contentLength).contentType("application/octet-stream").build());
        when(client.awsS3Client.getObjectTagging(any(GetObjectTaggingRequest.class)))
                .thenReturn(GetObjectTaggingResponse.builder().build());
        when(client.awsS3Client.getObject(any(GetObjectRequest.class))).thenReturn(new ResponseInputStream<>(
                GetObjectResponse.builder().contentLength(contentLength).build(), AbortableInputStream.create(source, abortable)));
        return client;
    }
}
