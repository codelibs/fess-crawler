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
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Map;
import java.util.stream.Stream;

import org.apache.ftpserver.FtpServer;
import org.apache.ftpserver.FtpServerFactory;
import org.apache.ftpserver.listener.ListenerFactory;
import org.apache.ftpserver.usermanager.impl.BaseUser;
import org.codelibs.fess.crawler.builder.RequestDataBuilder;
import org.codelibs.fess.crawler.client.fs.FileSystemClient;
import org.codelibs.fess.crawler.client.ftp.FtpAuthentication;
import org.codelibs.fess.crawler.client.ftp.FtpClient;
import org.codelibs.fess.crawler.client.http.Hc4HttpClient;
import org.codelibs.fess.crawler.client.http.Hc5HttpClient;
import org.codelibs.fess.crawler.client.http.HcHttpClient;
import org.codelibs.fess.crawler.container.StandardCrawlerContainer;
import org.codelibs.fess.crawler.entity.ResponseData;
import org.codelibs.fess.crawler.entity.UrlQueueImpl;
import org.codelibs.fess.crawler.helper.ContentLengthHelper;
import org.codelibs.fess.crawler.helper.MemoryDataHelper;
import org.codelibs.fess.crawler.helper.RobotsTxtHelper;
import org.codelibs.fess.crawler.helper.impl.MimeTypeHelperImpl;
import org.codelibs.fess.crawler.util.CrawlingParameterUtil;
import org.dbflute.utflute.core.PlainTestCase;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

/**
 * Every client tells the file name of the resource it returns.
 */
public class ClientFileNameTest extends PlainTestCase {

    private static final int FTP_PORT = 10932;

    private <T extends AbstractCrawlerClient> T createClient(final Class<T> clientClass) {
        final StandardCrawlerContainer container = new StandardCrawlerContainer()//
                .singleton("mimeTypeHelper", MimeTypeHelperImpl.class)//
                .singleton("contentLengthHelper", ContentLengthHelper.class)//
                .singleton("dataHelper", MemoryDataHelper.class)//
                .singleton("robotsTxtHelper", RobotsTxtHelper.class)//
                .singleton("client", clientClass);
        return container.getComponent("client");
    }

    @Test
    public void test_file() throws Exception {
        final Path dir = Files.createTempDirectory("file-name-");
        // characters that a file: URL encodes, and ones that a decoder would change
        final String name = "a+b %41 \u65e5.txt";
        final File file = Files.writeString(dir.resolve(name), "text").toFile();
        try (FileSystemClient client = createClient(FileSystemClient.class)) {
            try (ResponseData responseData = client.doGet(file.toURI().toASCIIString())) {
                assertEquals(name, responseData.getFileName());
            }
            try (ResponseData responseData =
                    client.execute(RequestDataBuilder.newRequestData().head().url(file.toURI().toASCIIString()).build())) {
                assertEquals(name, responseData.getFileName());
            }
            client.setMaxContentLength(1L);
            client.setSkipContentOverMaxLength(true);
            try (ResponseData responseData = client.doGet(file.toURI().toASCIIString())) {
                assertEquals(name, responseData.getFileName());
            }
        } finally {
            file.delete();
            dir.toFile().delete();
        }
    }

    @Test
    public void test_ftp() throws Exception {
        final Path home = Files.createTempDirectory("file-name-ftp-");
        final String name = "a+b %41.txt";
        Files.writeString(home.resolve(name), "text");
        final FtpServer server = startFtpServer(home.toFile());
        try (FtpClient client = createClient(FtpClient.class)) {
            final FtpAuthentication auth = new FtpAuthentication();
            auth.setUsername("testuser");
            auth.setPassword("testpass");
            client.setInitParameterMap(Map.of(FtpClient.FTP_AUTHENTICATIONS_PROPERTY, new FtpAuthentication[] { auth }));
            try (ResponseData responseData = client.doGet("ftp://localhost:" + FTP_PORT + "/" + name)) {
                assertEquals(name, responseData.getFileName());
            }
        } finally {
            server.stop();
            try (Stream<Path> paths = Files.walk(home)) {
                paths.sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
            }
        }
    }

    private FtpServer startFtpServer(final File home) throws Exception {
        final FtpServerFactory factory = new FtpServerFactory();
        final ListenerFactory listenerFactory = new ListenerFactory();
        listenerFactory.setPort(FTP_PORT);
        factory.addListener("default", listenerFactory.createListener());
        final BaseUser user = new BaseUser();
        user.setName("testuser");
        user.setPassword("testpass");
        user.setHomeDirectory(home.getAbsolutePath());
        factory.getUserManager().save(user);
        final FtpServer server = factory.createServer();
        server.start();
        return server;
    }

    @Test
    public void test_hc5() throws Exception {
        assertHttpFileName(createClient(Hc5HttpClient.class));
    }

    @Test
    public void test_hc4() throws Exception {
        assertHttpFileName(createClient(Hc4HttpClient.class));
    }

    @Test
    public void test_hc5_fileNameEncoding() throws Exception {
        assertFileNameEncoding(createClient(Hc5HttpClient.class));
    }

    @Test
    public void test_hc4_fileNameEncoding() throws Exception {
        assertFileNameEncoding(createClient(Hc4HttpClient.class));
    }

    /** The charset of the page that linked to the URL, which the URL queue carries. */
    @Test
    public void test_hc5_urlQueueEncoding() throws Exception {
        final HttpServer server = startHttpServer();
        final UrlQueueImpl<Long> urlQueue = new UrlQueueImpl<>();
        urlQueue.setEncoding("Shift_JIS");
        CrawlingParameterUtil.setUrlQueue(urlQueue);
        try (Hc5HttpClient client = createClient(Hc5HttpClient.class)) {
            client.init();
            assertFileName("\u65e5.txt", client, server, "/%93%FA.txt");
        } finally {
            CrawlingParameterUtil.setUrlQueue(null);
            server.stop(0);
        }
    }

    /** Bytes of UTF-8 are not read as the charset of the page, which reads any bytes. */
    @Test
    public void test_hc5_urlQueueEncoding_utf8() throws Exception {
        assertUrlQueueEncoding("Shift_JIS", "/%E6%97%A5.txt", "\u65e5.txt");
    }

    /** Bytes that neither UTF-8 nor the charset of the page reads are kept. */
    @Test
    public void test_hc5_urlQueueEncoding_unreadable() throws Exception {
        assertUrlQueueEncoding("EUC-JP", "/%93%FA.txt", "%93%FA.txt");
        assertUrlQueueEncoding(null, "/%93%FA.txt", "%93%FA.txt");
    }

    private void assertUrlQueueEncoding(final String encoding, final String path, final String expected) throws Exception {
        final HttpServer server = startHttpServer();
        final UrlQueueImpl<Long> urlQueue = new UrlQueueImpl<>();
        urlQueue.setEncoding(encoding);
        CrawlingParameterUtil.setUrlQueue(urlQueue);
        try (Hc5HttpClient client = createClient(Hc5HttpClient.class)) {
            client.init();
            assertFileName(expected, client, server, path);
        } finally {
            CrawlingParameterUtil.setUrlQueue(null);
            server.stop(0);
        }
    }

    private void assertHttpFileName(final HcHttpClient client) throws Exception {
        final HttpServer server = startHttpServer();
        try (client) {
            client.init();
            assertFileName("download", client, server, "/download?id=1");
            assertFileName("report.pdf", client, server, "/download?cd=report");
            assertFileName("\u65e5\u672c\u8a9e.pdf", client, server, "/download?cd=utf8");
            assertFileName("\u65e5.txt", client, server, "/%E6%97%A5.txt");
            // photo<U+202E>gpj.exe in filename*: the name of filename is taken, and else that of the URL
            assertFileName("report.pdf", client, server, "/download?cd=bidi");
            assertFileName("download", client, server, "/download?cd=bidiOnly");
            assertFileName("download", client, server, "/download?cd=bidiName");
            assertFileName(null, client, server, "/dir/");
            try (ResponseData responseData =
                    client.execute(RequestDataBuilder.newRequestData().head().url(baseUrl(server) + "/download?cd=report").build())) {
                assertEquals("report.pdf", responseData.getFileName());
            }
            client.setMaxContentLength(1L);
            client.setSkipContentOverMaxLength(true);
            assertFileName("report.pdf", client, server, "/download?cd=report");
        } finally {
            server.stop(0);
        }
    }

    private void assertFileNameEncoding(final HcHttpClient client) throws Exception {
        final HttpServer server = startHttpServer();
        try (client) {
            client.setInitParameterMap(Map.of(AbstractCrawlerClient.FILE_NAME_ENCODING, "Shift_JIS"));
            client.init();
            assertFileName("\u65e5.txt", client, server, "/%93%FA.txt");
        } finally {
            server.stop(0);
        }
    }

    private void assertFileName(final String expected, final HcHttpClient client, final HttpServer server, final String path)
            throws IOException {
        try (ResponseData responseData = client.doGet(baseUrl(server) + path)) {
            assertEquals(expected, responseData.getFileName());
        }
    }

    private static String baseUrl(final HttpServer server) {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static HttpServer startHttpServer() throws IOException {
        final HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            final String query = exchange.getRequestURI().getQuery();
            if ("cd=report".equals(query)) {
                exchange.getResponseHeaders().add("Content-Disposition", "attachment; filename=\"report.pdf\"");
            } else if ("cd=bidi".equals(query)) {
                exchange.getResponseHeaders()
                        .add("Content-Disposition", "attachment; filename*=UTF-8''photo%E2%80%AEgpj.exe; filename=\"report.pdf\"");
            } else if ("cd=bidiOnly".equals(query)) {
                exchange.getResponseHeaders().add("Content-Disposition", "attachment; filename*=UTF-8''photo%E2%80%AEgpj.exe");
            } else if ("cd=bidiName".equals(query)) {
                exchange.getResponseHeaders().add("Content-Disposition", "attachment; filename=\"photo%E2%80%AEgpj.exe\"");
            } else if ("cd=utf8".equals(query)) {
                // the server writes one byte per character
                exchange.getResponseHeaders()
                        .add("Content-Disposition",
                                new String("attachment; filename=\"\u65e5\u672c\u8a9e.pdf\"".getBytes(StandardCharsets.UTF_8),
                                        StandardCharsets.ISO_8859_1));
            }
            exchange.getResponseHeaders().add("Content-Type", "text/plain");
            exchange.sendResponseHeaders(200, 4);
            try (OutputStream out = exchange.getResponseBody()) {
                if (!"HEAD".equals(exchange.getRequestMethod())) {
                    out.write("text".getBytes(StandardCharsets.UTF_8));
                }
            }
        });
        server.start();
        return server;
    }
}
