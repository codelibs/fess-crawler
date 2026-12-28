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
package org.codelibs.fess.net.protocol.s3;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import org.codelibs.fess.crawler.container.StandardCrawlerContainer;
import org.dbflute.utflute.core.PlainTestCase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;

import com.sun.net.httpserver.HttpServer;

import software.amazon.awssdk.auth.credentials.AnonymousCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

/**
 * Test class for {@link Handler} and its inner class {@link Handler.S3URLConnection}.
 */
public class HandlerTest extends PlainTestCase {

    private static final String CONTENT = "hello";

    private HttpServer server;

    @Override
    protected void setUp(final TestInfo testInfo) throws Exception {
        super.setUp(testInfo);
        new StandardCrawlerContainer();
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            final byte[] body = CONTENT.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/plain");
            if ("HEAD".equals(exchange.getRequestMethod())) {
                exchange.getResponseHeaders().add("Content-Length", String.valueOf(body.length));
                exchange.sendResponseHeaders(200, -1);
            } else {
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
            exchange.close();
        });
        server.start();
    }

    @Override
    @AfterEach
    protected void tearDown(final TestInfo testInfo) throws Exception {
        server.stop(0);
        super.tearDown(testInfo);
    }

    /**
     * A URL connection cannot be closed, so a client per connection is never released.
     * All connections of a handler therefore have to use one client.
     */
    @Test
    public void test_connectionsShareOneClient() throws Exception {
        final AtomicInteger created = new AtomicInteger();
        final Handler handler = new Handler() {
            @Override
            protected S3Client createS3Client() throws IOException {
                created.incrementAndGet();
                return S3Client.builder()
                        .endpointOverride(URI.create("http://" + server.getAddress().getHostString() + ":" + server.getAddress().getPort()))
                        .region(Region.US_EAST_1)
                        .forcePathStyle(true)
                        .credentialsProvider(AnonymousCredentialsProvider.create())
                        .build();
            }
        };

        for (final String name : new String[] { "a.txt", "b.txt" }) {
            final URLConnection connection = handler.openConnection(new URL("s3://bucket/" + name));
            assertEquals((long) CONTENT.length(), connection.getContentLengthLong());
            assertEquals("text/plain", connection.getContentType());
            try (InputStream in = connection.getInputStream()) {
                assertEquals(CONTENT, new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        }

        assertEquals(1, created.get());
    }

    /**
     * A failure without a response, such as a refused connection or an exhausted connection pool,
     * is reported the way {@link URLConnection} declares it.
     */
    @Test
    public void test_clientFailureIsIOException() throws Exception {
        final int port = server.getAddress().getPort();
        final String host = server.getAddress().getHostString();
        server.stop(0);
        final Handler handler = new Handler() {
            @Override
            protected S3Client createS3Client() throws IOException {
                return S3Client.builder()
                        .endpointOverride(URI.create("http://" + host + ":" + port))
                        .region(Region.US_EAST_1)
                        .forcePathStyle(true)
                        .credentialsProvider(AnonymousCredentialsProvider.create())
                        .build();
            }
        };

        final URLConnection connection = handler.openConnection(new URL("s3://bucket/a.txt"));
        assertEquals(-1L, connection.getContentLengthLong());
        Assertions.assertThrows(IOException.class, () -> connection.getInputStream());
    }
}
