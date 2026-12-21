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
package org.codelibs.fess.crawler.client;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.ftpserver.FtpServer;
import org.apache.ftpserver.FtpServerFactory;
import org.apache.ftpserver.ftplet.DefaultFtplet;
import org.apache.ftpserver.ftplet.FtpException;
import org.apache.ftpserver.ftplet.FtpRequest;
import org.apache.ftpserver.ftplet.FtpSession;
import org.apache.ftpserver.ftplet.Ftplet;
import org.apache.ftpserver.ftplet.FtpletResult;
import org.apache.ftpserver.impl.DefaultFtpServer;
import org.apache.ftpserver.listener.ListenerFactory;
import org.apache.ftpserver.usermanager.impl.BaseUser;
import org.codelibs.core.io.InputStreamUtil;
import org.codelibs.fess.crawler.client.fs.FileSystemClient;
import org.codelibs.fess.crawler.client.ftp.FtpAuthentication;
import org.codelibs.fess.crawler.client.ftp.FtpClient;
import org.codelibs.fess.crawler.client.http.Hc4HttpClient;
import org.codelibs.fess.crawler.client.http.Hc5HttpClient;
import org.codelibs.fess.crawler.client.http.HcHttpClient;
import org.codelibs.fess.crawler.container.StandardCrawlerContainer;
import org.codelibs.fess.crawler.entity.ResponseData;
import org.codelibs.fess.crawler.exception.MaxLengthExceededException;
import org.codelibs.fess.crawler.helper.ContentLengthHelper;
import org.codelibs.fess.crawler.helper.MemoryDataHelper;
import org.codelibs.fess.crawler.helper.RobotsTxtHelper;
import org.codelibs.fess.crawler.helper.impl.MimeTypeHelperImpl;
import org.dbflute.utflute.core.PlainTestCase;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

/**
 * A client with skipContentOverMaxLength returns a resource over the content length limit without its content,
 * and with everything else it knows about it. Without it the resource is rejected, as before.
 */
public class SkipContentOverMaxLengthTest extends PlainTestCase {

    private static final long LIMIT = 4L;

    private static final byte[] BODY = "0123456789".getBytes(StandardCharsets.UTF_8);

    private static final int FTP_PORT = 10931;

    private <T extends AbstractCrawlerClient> T createClient(final Class<T> clientClass, final long maxLength) {
        return createClient(clientClass, maxLength, Map.of());
    }

    private <T extends AbstractCrawlerClient> T createClient(final Class<T> clientClass, final long maxLength,
            final Map<String, Long> typeLimits) {
        final StandardCrawlerContainer container = new StandardCrawlerContainer()//
                .singleton("mimeTypeHelper", MimeTypeHelperImpl.class)//
                .singleton("contentLengthHelper", ContentLengthHelper.class)//
                .singleton("dataHelper", MemoryDataHelper.class)//
                .singleton("robotsTxtHelper", RobotsTxtHelper.class)//
                .singleton("client", clientClass);
        final ContentLengthHelper contentLengthHelper = container.getComponent("contentLengthHelper");
        contentLengthHelper.setDefaultMaxLength(maxLength);
        typeLimits.forEach(contentLengthHelper::addMaxLength);
        return container.getComponent("client");
    }

    private void assertSkipped(final ResponseData responseData) throws IOException {
        assertTrue(responseData.isOverMaxContentLength());
        assertEquals(200, responseData.getHttpStatusCode());
        assertTrue(responseData.hasResponseBody());
        try (var in = responseData.getResponseBody()) {
            assertEquals(0, InputStreamUtil.getBytes(in).length);
        }
    }

    private static String createFile() throws IOException {
        final File file = File.createTempFile("over-max-length-", ".txt");
        file.deleteOnExit();
        Files.write(file.toPath(), BODY);
        return file.toURI().toString();
    }

    @Test
    public void test_file_get() throws Exception {
        try (FileSystemClient client = createClient(FileSystemClient.class, LIMIT)) {
            client.setSkipContentOverMaxLength(true);
            try (ResponseData responseData = client.doGet(createFile())) {
                assertSkipped(responseData);
                assertEquals((long) BODY.length, responseData.getContentLength());
                assertEquals("text/plain", responseData.getMimeType());
                assertNotNull(responseData.getLastModified());
                assertNotNull(responseData.getMetaDataMap().get(FileSystemClient.FS_FILE_USER));
            }
        }
    }

    @Test
    public void test_file_head_withInitParameter() throws Exception {
        try (FileSystemClient client = createClient(FileSystemClient.class, LIMIT)) {
            client.setInitParameterMap(Map.of(AbstractCrawlerClient.SKIP_CONTENT_OVER_MAX_LENGTH, "true"));
            try (ResponseData responseData = client
                    .execute(org.codelibs.fess.crawler.builder.RequestDataBuilder.newRequestData().head().url(createFile()).build())) {
                assertTrue(responseData.isOverMaxContentLength());
                assertEquals((long) BODY.length, responseData.getContentLength());
            }
        }
    }

    /** The limit of the client itself, which is checked before the MIME type is known. */
    @Test
    public void test_file_clientLimit() throws Exception {
        try (FileSystemClient client = createClient(FileSystemClient.class, 100L)) {
            client.setMaxContentLength(LIMIT);
            client.setSkipContentOverMaxLength(true);
            try (ResponseData responseData = client.doGet(createFile())) {
                assertSkipped(responseData);
                assertEquals("text/plain", responseData.getMimeType());
                assertNotNull(responseData.getMetaDataMap().get(FileSystemClient.FS_FILE_USER));
            }
        }
    }

    @Test
    public void test_file_withinLimit() throws Exception {
        try (FileSystemClient client = createClient(FileSystemClient.class, 100L)) {
            client.setSkipContentOverMaxLength(true);
            try (ResponseData responseData = client.doGet(createFile())) {
                assertFalse(responseData.isOverMaxContentLength());
                assertEquals(BODY.length, InputStreamUtil.getBytes(responseData.getResponseBody()).length);
            }
        }
    }

    @Test
    public void test_file_rejectedByDefault() throws Exception {
        try (FileSystemClient client = createClient(FileSystemClient.class, LIMIT)) {
            client.doGet(createFile());
            fail();
        } catch (final MaxLengthExceededException e) {
            assertTrue(e.getMessage().contains("over 4 byte"));
        }
    }

    @Test
    public void test_hc5_declaredLength() throws Exception {
        assertHttpSkipped(createClient(Hc5HttpClient.class, LIMIT), false);
    }

    @Test
    public void test_hc5_chunked() throws Exception {
        assertHttpSkipped(createClient(Hc5HttpClient.class, LIMIT), true);
    }

    @Test
    public void test_hc4_declaredLength() throws Exception {
        assertHttpSkipped(createClient(Hc4HttpClient.class, LIMIT), false);
    }

    @Test
    public void test_hc4_chunked() throws Exception {
        assertHttpSkipped(createClient(Hc4HttpClient.class, LIMIT), true);
    }

    @Test
    public void test_hc5_clientLimit() throws Exception {
        final Hc5HttpClient client = createClient(Hc5HttpClient.class, 100L);
        client.setMaxContentLength(LIMIT);
        assertHttpSkipped(client, false);
    }

    private void assertHttpSkipped(final HcHttpClient client, final boolean chunked) throws Exception {
        final HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "text/plain; charset=UTF-8");
            exchange.sendResponseHeaders(200, chunked ? 0 : BODY.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(BODY);
            }
        });
        server.start();
        try (client) {
            client.setSkipContentOverMaxLength(true);
            client.init();
            try (ResponseData responseData = client.doGet("http://127.0.0.1:" + server.getAddress().getPort() + "/a.txt")) {
                assertSkipped(responseData);
                assertEquals("text/plain", responseData.getMimeType());
                if (!chunked) {
                    assertEquals((long) BODY.length, responseData.getContentLength());
                }
            }
        } finally {
            server.stop(0);
        }
    }

    @Test
    public void test_ftp() throws Exception {
        assertFtpSkipped(createClient(FtpClient.class, LIMIT), null);
    }

    @Test
    public void test_ftp_clientLimit() throws Exception {
        assertFtpSkipped(createClient(FtpClient.class, 100L), LIMIT);
    }

    private void assertFtpSkipped(final FtpClient client, final Long clientLimit) throws Exception {
        final File home = Files.createTempDirectory("over-max-length-ftp").toFile();
        home.deleteOnExit();
        final File file = new File(home, "a.txt");
        file.deleteOnExit();
        Files.write(file.toPath(), BODY);
        final FtpServer server = startFtpServer(home);
        try (client) {
            final FtpAuthentication auth = new FtpAuthentication();
            auth.setUsername("testuser");
            auth.setPassword("testpass");
            client.setInitParameterMap(Map.of(FtpClient.FTP_AUTHENTICATIONS_PROPERTY, new FtpAuthentication[] { auth }));
            client.setMaxContentLength(clientLimit);
            client.setSkipContentOverMaxLength(true);
            try (ResponseData responseData = client.doGet("ftp://localhost:" + FTP_PORT + "/a.txt")) {
                assertSkipped(responseData);
                assertEquals((long) BODY.length, responseData.getContentLength());
                assertEquals("text/plain", responseData.getMimeType());
                assertNotNull(responseData.getMetaDataMap().get(FtpClient.FTP_FILE_USER));
            }
        } finally {
            server.stop();
        }
    }

    private static FtpServer startFtpServer(final File home) throws FtpException {
        return startFtpServer(home, new AtomicInteger());
    }

    private static FtpServer startFtpServer(final File home, final AtomicInteger downloads) throws FtpException {
        final FtpServerFactory factory = new FtpServerFactory();
        final ListenerFactory listenerFactory = new ListenerFactory();
        listenerFactory.setPort(FTP_PORT);
        factory.addListener("default", listenerFactory.createListener());
        // the server clears the map when it stops, so it must not be an immutable one
        final Map<String, Ftplet> ftplets = new HashMap<>();
        ftplets.put("counter", new DefaultFtplet() {
            @Override
            public FtpletResult onDownloadStart(final FtpSession session, final FtpRequest request) {
                downloads.incrementAndGet();
                return FtpletResult.DEFAULT;
            }
        });
        factory.setFtplets(ftplets);
        final BaseUser user = new BaseUser();
        user.setName("testuser");
        user.setPassword("testpass");
        user.setHomeDirectory(home.getAbsolutePath());
        factory.getUserManager().save(user);
        final FtpServer server = factory.createServer();
        server.start();
        return server;
    }

    private FtpClient createFtpClient(final long defaultMaxLength, final Map<String, Long> typeLimits, final boolean skip) {
        final FtpClient client = createClient(FtpClient.class, defaultMaxLength, typeLimits);
        final FtpAuthentication auth = new FtpAuthentication();
        auth.setUsername("testuser");
        auth.setPassword("testpass");
        client.setInitParameterMap(Map.of(FtpClient.FTP_AUTHENTICATIONS_PROPERTY, new FtpAuthentication[] { auth }));
        client.setSkipContentOverMaxLength(skip);
        return client;
    }

    private File createFtpHome() throws IOException {
        final File home = Files.createTempDirectory("over-max-length-ftp").toFile();
        home.deleteOnExit();
        final File file = new File(home, "a.txt");
        file.deleteOnExit();
        Files.write(file.toPath(), BODY);
        return home;
    }

    /** A file over the limit of every MIME type is not retrieved from the server. */
    @Test
    public void test_ftp_overLimitIsNotRetrieved() throws Exception {
        final AtomicInteger downloads = new AtomicInteger();
        final FtpServer server = startFtpServer(createFtpHome(), downloads);
        try (FtpClient client = createFtpClient(LIMIT, Map.of(), true)) {
            try (ResponseData responseData = client.doGet("ftp://localhost:" + FTP_PORT + "/a.txt")) {
                assertSkipped(responseData);
                assertEquals((long) BODY.length, responseData.getContentLength());
                assertEquals("text/plain", responseData.getMimeType());
            }
            assertEquals(0, downloads.get());
        } finally {
            server.stop();
        }
    }

    @Test
    public void test_ftp_overLimitIsRejectedWithoutRetrieval() throws Exception {
        final AtomicInteger downloads = new AtomicInteger();
        final FtpServer server = startFtpServer(createFtpHome(), downloads);
        try (FtpClient client = createFtpClient(LIMIT, Map.of(), false)) {
            client.doGet("ftp://localhost:" + FTP_PORT + "/a.txt");
            fail();
        } catch (final MaxLengthExceededException e) {
            assertTrue(e.getMessage().contains("over 4 byte"));
            assertEquals(0, downloads.get());
        } finally {
            server.stop();
        }
    }

    /** A rejected file leaves its connection to the server for the next request. */
    @Test
    public void test_ftp_rejectedFileKeepsTheConnection() throws Exception {
        assertRejectedFilesKeepTheConnection(createFtpClient(LIMIT, Map.of(), false));
    }

    @Test
    public void test_ftp_fileOverClientLimitKeepsTheConnection() throws Exception {
        final FtpClient client = createFtpClient(100L, Map.of(), false);
        client.setMaxContentLength(LIMIT);
        assertRejectedFilesKeepTheConnection(client);
    }

    private void assertRejectedFilesKeepTheConnection(final FtpClient client) throws Exception {
        final FtpServer server = startFtpServer(createFtpHome());
        try (client) {
            for (int i = 0; i < 3; i++) {
                try {
                    client.doGet("ftp://localhost:" + FTP_PORT + "/a.txt");
                    fail();
                } catch (final MaxLengthExceededException e) {
                    // rejected
                }
            }
            assertEquals(1, ((DefaultFtpServer) server).getServerContext().getFtpStatistics().getTotalLoginNumber());
        } finally {
            server.stop();
        }
    }

    /** A file over the default limit is retrieved when the limit of its MIME type is larger, and kept. */
    @Test
    public void test_ftp_overDefaultLimitButWithinTypeLimit() throws Exception {
        final AtomicInteger downloads = new AtomicInteger();
        final FtpServer server = startFtpServer(createFtpHome(), downloads);
        try (FtpClient client = createFtpClient(LIMIT, Map.of("text/plain", 100L), true)) {
            try (ResponseData responseData = client.doGet("ftp://localhost:" + FTP_PORT + "/a.txt")) {
                assertFalse(responseData.isOverMaxContentLength());
                assertEquals(BODY.length, InputStreamUtil.getBytes(responseData.getResponseBody()).length);
            }
            assertEquals(1, downloads.get());
        } finally {
            server.stop();
        }
    }

    /** A file over the limit of its MIME type, but not over the larger limit of another type, is retrieved first. */
    @Test
    public void test_ftp_overTypeLimitButWithinOtherTypeLimit() throws Exception {
        final AtomicInteger downloads = new AtomicInteger();
        final FtpServer server = startFtpServer(createFtpHome(), downloads);
        try (FtpClient client = createFtpClient(100L, Map.of("text/plain", LIMIT), true)) {
            try (ResponseData responseData = client.doGet("ftp://localhost:" + FTP_PORT + "/a.txt")) {
                assertSkipped(responseData);
            }
            assertEquals(1, downloads.get());
        } finally {
            server.stop();
        }
    }

    @Test
    public void test_ftp_headIsNotChecked() throws Exception {
        final FtpServer server = startFtpServer(createFtpHome());
        try (FtpClient client = createFtpClient(LIMIT, Map.of(), true)) {
            try (ResponseData responseData = client.doHead("ftp://localhost:" + FTP_PORT + "/a.txt")) {
                assertFalse(responseData.isOverMaxContentLength());
                assertEquals((long) BODY.length, responseData.getContentLength());
            }
        } finally {
            server.stop();
        }
    }
}
