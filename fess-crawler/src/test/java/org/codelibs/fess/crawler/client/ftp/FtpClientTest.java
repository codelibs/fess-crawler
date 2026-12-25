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
package org.codelibs.fess.crawler.client.ftp;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.apache.commons.net.ftp.FTPClient;
import org.apache.commons.net.ftp.FTPFile;
import org.apache.ftpserver.FtpServer;
import org.apache.ftpserver.FtpServerFactory;
import org.apache.ftpserver.ftplet.DefaultFtpReply;
import org.apache.ftpserver.ftplet.DefaultFtplet;
import org.apache.ftpserver.ftplet.FtpException;
import org.apache.ftpserver.ftplet.FtpRequest;
import org.apache.ftpserver.ftplet.FtpSession;
import org.apache.ftpserver.ftplet.FtpStatistics;
import org.apache.ftpserver.ftplet.Ftplet;
import org.apache.ftpserver.ftplet.FtpletResult;
import org.apache.ftpserver.ftplet.UserManager;
import org.apache.ftpserver.impl.DefaultFtpServer;
import org.apache.ftpserver.listener.ListenerFactory;
import org.apache.ftpserver.usermanager.impl.BaseUser;
import org.codelibs.core.io.InputStreamUtil;
import org.codelibs.core.io.ResourceUtil;
import org.codelibs.fess.crawler.Constants;
import org.codelibs.fess.crawler.client.ftp.FtpClient.FtpInfo;
import org.codelibs.fess.crawler.container.StandardCrawlerContainer;
import org.codelibs.fess.crawler.entity.RequestData;
import org.codelibs.fess.crawler.entity.ResponseData;
import org.codelibs.fess.crawler.exception.ChildUrlsException;
import org.codelibs.fess.crawler.exception.CrawlerLoginFailureException;
import org.codelibs.fess.crawler.exception.CrawlingAccessException;
import org.codelibs.fess.crawler.helper.impl.MimeTypeHelperImpl;
import org.dbflute.utflute.core.PlainTestCase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.Timeout;

/**
 * @author shinsuke
 *
 */
public class FtpClientTest extends PlainTestCase {
    private static final int FTP_PORT = 10021;

    public FtpClient ftpClient;

    @Override
    protected void setUp(final TestInfo testInfo) throws Exception {
        super.setUp(testInfo);
        StandardCrawlerContainer container = new StandardCrawlerContainer().singleton("mimeTypeHelper", MimeTypeHelperImpl.class)//
                .singleton("ftpClient", FtpClient.class);
        ftpClient = container.getComponent("ftpClient");
    }

    public FtpServer startFtpServer(int port, String username, String password) throws FtpException {
        return startFtpServer(port, username, password, username == null ? null : ResourceUtil.getResourceAsFile("test"));
    }

    private FtpServer startFtpServer(final int port, final String username, final String password, final File homeDir) throws FtpException {
        return startFtpServer(port, username, password, homeDir, Map.of());
    }

    private FtpServer startFtpServer(final int port, final String username, final String password, final File homeDir,
            final Map<String, Ftplet> ftplets) throws FtpException {
        FtpServerFactory factory = new FtpServerFactory();
        factory.setFtplets(new HashMap<>(ftplets));
        ListenerFactory lisnerFactory = new ListenerFactory();
        lisnerFactory.setPort(port);
        factory.addListener("default", lisnerFactory.createListener());

        if (username != null) {
            UserManager userManager = factory.getUserManager();
            BaseUser ftpUser = new BaseUser();
            ftpUser.setName(username);
            ftpUser.setPassword(password);
            String path = homeDir.getAbsolutePath();
            ftpUser.setHomeDirectory(path);

            userManager.save(ftpUser);
        }

        FtpServer server = factory.createServer();
        server.start();
        return server;
    }

    @Test
    public void test_doGet_root_dir() throws FtpException {
        FtpServer server = null;
        try {
            String username = "testuser";
            String password = "testpass";
            server = startFtpServer(FTP_PORT, username, password);
            Map<String, Object> params = new HashMap<String, Object>();
            FtpAuthentication auth = new FtpAuthentication();
            auth.setUsername(username);
            auth.setPassword(password);
            params.put(FtpClient.FTP_AUTHENTICATIONS_PROPERTY, new FtpAuthentication[] { auth });
            ftpClient.setInitParameterMap(params);

            ftpClient.doGet("ftp://localhost:" + FTP_PORT + "/");
            fail();
        } catch (final ChildUrlsException e) {
            final Set<RequestData> urlSet = e.getChildUrlList();
            assertEquals(5, urlSet.size());
            final List<String> urlList = urlSet.stream().map(x -> x.getUrl()).sorted().toList();
            assertEquals("ftp://localhost:10021/dir1", urlList.get(0));
            assertEquals("ftp://localhost:10021/dir2", urlList.get(1));
            assertEquals("ftp://localhost:10021/text 3.txt", urlList.get(2));
            assertEquals("ftp://localhost:10021/text1.txt", urlList.get(3));
            assertEquals("ftp://localhost:10021/text2.txt", urlList.get(4));
        } finally {
            if (server != null) {
                server.stop();
            }
        }
    }

    @Test
    public void test_doGet_dir1() throws FtpException {
        FtpServer server = null;
        try {
            String username = "testuser";
            String password = "testpass";
            server = startFtpServer(FTP_PORT, username, password);
            Map<String, Object> params = new HashMap<String, Object>();
            FtpAuthentication auth = new FtpAuthentication();
            auth.setUsername(username);
            auth.setPassword(password);
            params.put(FtpClient.FTP_AUTHENTICATIONS_PROPERTY, new FtpAuthentication[] { auth });
            ftpClient.setInitParameterMap(params);

            ftpClient.doGet("ftp://localhost:" + FTP_PORT + "/dir1");
            fail();
        } catch (final ChildUrlsException e) {
            final Set<RequestData> urlSet = e.getChildUrlList();
            assertEquals(1, urlSet.size());
            for (final RequestData requestData : urlSet.toArray(new RequestData[urlSet.size()])) {
                String url = requestData.getUrl();
                assertTrue(url.contains("dir1/test3.txt"));
            }
        } finally {
            if (server != null) {
                server.stop();
            }
        }
    }

    @Test
    public void test_doGet_file() throws Exception {
        FtpServer server = null;
        try {
            String username = "testuser";
            String password = "testpass";
            server = startFtpServer(FTP_PORT, username, password);
            Map<String, Object> params = new HashMap<String, Object>();
            FtpAuthentication auth = new FtpAuthentication();
            auth.setUsername(username);
            auth.setPassword(password);
            params.put(FtpClient.FTP_AUTHENTICATIONS_PROPERTY, new FtpAuthentication[] { auth });
            ftpClient.setInitParameterMap(params);
            final ResponseData responseData = ftpClient.doGet("ftp://localhost:" + FTP_PORT + "/text1.txt");
            assertEquals(200, responseData.getHttpStatusCode());
            assertEquals("UTF-8", responseData.getCharSet());
            assertTrue(6 == responseData.getContentLength());
            assertNotNull(responseData.getLastModified());
            assertEquals(Constants.GET_METHOD, responseData.getMethod());
            assertEquals("text/plain", responseData.getMimeType());
            assertTrue(responseData.getUrl().endsWith("text1.txt"));
            final String content = new String(InputStreamUtil.getBytes(responseData.getResponseBody()), "UTF-8");
            assertEquals("test1", content.trim());
        } finally {
            if (server != null) {
                server.stop();
            }
        }
    }

    @Test
    public void test_doGet_file_with_space() throws Exception {
        FtpServer server = null;
        try {
            String username = "testuser";
            String password = "testpass";
            server = startFtpServer(FTP_PORT, username, password);
            Map<String, Object> params = new HashMap<String, Object>();
            FtpAuthentication auth = new FtpAuthentication();
            auth.setUsername(username);
            auth.setPassword(password);
            params.put(FtpClient.FTP_AUTHENTICATIONS_PROPERTY, new FtpAuthentication[] { auth });
            ftpClient.setInitParameterMap(params);
            final ResponseData responseData = ftpClient.doGet("ftp://localhost:" + FTP_PORT + "/text 3.txt");
            assertEquals(200, responseData.getHttpStatusCode());
            assertEquals("UTF-8", responseData.getCharSet());
            assertEquals(6L, responseData.getContentLength());
            assertNotNull(responseData.getLastModified());
            assertEquals(Constants.GET_METHOD, responseData.getMethod());
            assertEquals("text/plain", responseData.getMimeType());
            assertTrue(responseData.getUrl().endsWith("text 3.txt"));
            final String content = new String(InputStreamUtil.getBytes(responseData.getResponseBody()), "UTF-8");
            assertEquals("test3\n", content);
        } finally {
            if (server != null) {
                server.stop();
            }
        }
    }

    /** Characters that java.net.URI rejects or reads as a query or a fragment are ordinary in a file name. */
    @Test
    public void test_doGet_specialCharacterNames() throws Exception {
        final String[] names = { "hash#1.txt", "question?.txt", "br[1].txt", "brace{1}.txt", "pipe|x.txt", "caret^1.txt",
                "ideo\u3000space.txt", "dir#2/inner [1].txt" };
        final Path home = Files.createTempDirectory("ftp-names");
        for (final String name : names) {
            final Path file = home.resolve(name);
            Files.createDirectories(file.getParent());
            Files.write(file, name.getBytes(StandardCharsets.UTF_8));
        }
        FtpServer server = null;
        try {
            server = startFtpServer(FTP_PORT, "testuser", "testpass", home.toFile());
            final Map<String, Object> params = new HashMap<String, Object>();
            final FtpAuthentication auth = new FtpAuthentication();
            auth.setUsername("testuser");
            auth.setPassword("testpass");
            params.put(FtpClient.FTP_AUTHENTICATIONS_PROPERTY, new FtpAuthentication[] { auth });
            ftpClient.setInitParameterMap(params);

            final String root = "ftp://localhost:" + FTP_PORT + "/";
            for (final String name : names) {
                final ResponseData responseData = ftpClient.doGet(root + name);
                assertEquals(200, responseData.getHttpStatusCode());
                assertEquals(root + name, responseData.getUrl());
                assertEquals(name, new String(InputStreamUtil.getBytes(responseData.getResponseBody()), StandardCharsets.UTF_8));
            }
            try {
                ftpClient.doGet(root + "dir#2");
                fail();
            } catch (final ChildUrlsException e) {
                assertEquals(root + "dir#2/inner [1].txt", e.getChildUrlList().iterator().next().getUrl());
            }
        } finally {
            if (server != null) {
                server.stop();
            }
            try (Stream<Path> paths = Files.walk(home)) {
                paths.sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
            }
        }
    }

    /**
     * A directory name that the server would take for an option or a pattern of LIST lists that directory, and the
     * connection that the listing leaves in the directory serves the next request.
     */
    @Test
    public void test_doGet_optionAndPatternDirectoryNames() throws Exception {
        final String[] dirs = { "-d", "-l.d", "-R", "[ab]", "a", "b", "d*", "d?", "d1", "d1/-d", "sp ace", "\u65e5\u672c\u8a9e" };
        final Path home = Files.createTempDirectory("ftp-dirs-");
        for (final String dir : dirs) {
            Files.createDirectories(home.resolve(dir));
            Files.writeString(home.resolve(dir).resolve("in.txt"), dir, StandardCharsets.UTF_8);
        }
        FtpServer server = null;
        try {
            server = startFtpServer(FTP_PORT, "testuser", "testpass", home.toFile());
            ftpClient.setInitParameterMap(authenticationParams("testuser", "testpass"));

            final String root = "ftp://localhost:" + FTP_PORT + "/";
            for (final String dir : dirs) {
                final List<String> expected =
                        "d1".equals(dir) ? List.of(root + "d1/-d", root + "d1/in.txt") : List.of(root + dir + "/in.txt");
                try {
                    ftpClient.doGet(root + dir);
                    fail();
                } catch (final ChildUrlsException e) {
                    assertEquals(expected, e.getChildUrlList().stream().map(RequestData::getUrl).sorted().toList());
                }
                try (ResponseData responseData = ftpClient.doGet(root + dir + "/in.txt")) {
                    assertEquals(200, responseData.getHttpStatusCode());
                    assertEquals(dir, new String(InputStreamUtil.getBytes(responseData.getResponseBody()), StandardCharsets.UTF_8));
                }
            }
            assertEquals(1, ((DefaultFtpServer) server).getServerContext().getFtpStatistics().getTotalLoginNumber());
        } finally {
            if (server != null) {
                server.stop();
            }
            try (Stream<Path> paths = Files.walk(home)) {
                paths.sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
            }
        }
    }

    /** A directory that the server does not let the client enter is a failure, not a directory with no files. */
    @Test
    public void test_doGet_directoryNotEntered() throws Exception {
        final Ftplet refuseDir1 = new DefaultFtplet() {
            @Override
            public FtpletResult beforeCommand(final FtpSession session, final FtpRequest request) throws FtpException, IOException {
                if ("CWD".equals(request.getCommand()) && "/dir1".equals(request.getArgument())) {
                    session.write(new DefaultFtpReply(550, "Failed to change directory."));
                    return FtpletResult.SKIP;
                }
                return FtpletResult.DEFAULT;
            }
        };
        FtpServer server = null;
        try {
            server = startFtpServer(FTP_PORT, "testuser", "testpass", ResourceUtil.getResourceAsFile("test"),
                    Map.of("refuseDir1", refuseDir1));
            ftpClient.setInitParameterMap(authenticationParams("testuser", "testpass"));
            try {
                ftpClient.doGet("ftp://localhost:" + FTP_PORT + "/dir1");
                fail();
            } catch (final CrawlingAccessException e) {
                assertEquals("Failed FTP request: 550 Failed to change directory.", e.getMessage());
            }
            assertEquals(0, waitForConnectionsToClose(server));
        } finally {
            if (server != null) {
                server.stop();
            }
        }
    }

    @Test
    public void test_ftpInfo_specialCharacters() {
        final String value = "ftp://123.123.123.123/d#1/a?b [1]{2}|^%41\u3000.txt";
        final FtpInfo ftpInfo = new FtpClient.FtpInfo(value, Constants.UTF_8);
        assertEquals(value, ftpInfo.toUrl());
        assertEquals("123.123.123.123", ftpInfo.getHost());
        assertEquals("/d#1", ftpInfo.getParent());
        assertEquals("a?b [1]{2}|^%41\u3000.txt", ftpInfo.getName());
    }

    @Test
    public void test_ftpInfo() {
        String value;
        FtpInfo ftpInfo;

        try {
            ftpInfo = new FtpClient.FtpInfo(null, Constants.UTF_8);
            fail();
        } catch (CrawlingAccessException e) {
            // ignore
        }

        try {
            ftpInfo = new FtpClient.FtpInfo("", Constants.UTF_8);
            fail();
        } catch (CrawlingAccessException e) {
            // ignore
        }

        try {
            ftpInfo = new FtpClient.FtpInfo("abc", Constants.UTF_8);
            fail();
        } catch (CrawlingAccessException e) {
            // ignore
        }

        value = "ftp://123.123.123.123:9999/";
        ftpInfo = new FtpClient.FtpInfo(value, Constants.UTF_8);
        assertEquals(value, ftpInfo.toUrl());
        assertEquals("123.123.123.123:9999", ftpInfo.getCacheKey());
        assertEquals("123.123.123.123", ftpInfo.getHost());
        assertEquals(9999, ftpInfo.getPort());
        assertEquals("/", ftpInfo.getParent());
        assertNull(ftpInfo.getName());

        value = "ftp://123.123.123.123/test.txt";
        ftpInfo = new FtpClient.FtpInfo(value, Constants.UTF_8);
        assertEquals(value, ftpInfo.toUrl());
        assertEquals("123.123.123.123:21", ftpInfo.getCacheKey());
        assertEquals("123.123.123.123", ftpInfo.getHost());
        assertEquals(21, ftpInfo.getPort());
        assertEquals("/", ftpInfo.getParent());
        assertEquals("test.txt", ftpInfo.getName());

        value = "ftp://123.123.123.123/aaa/../test.txt";
        ftpInfo = new FtpClient.FtpInfo(value, Constants.UTF_8);
        assertEquals("ftp://123.123.123.123/test.txt", ftpInfo.toUrl());
        assertEquals("123.123.123.123:21", ftpInfo.getCacheKey());
        assertEquals("123.123.123.123", ftpInfo.getHost());
        assertEquals(21, ftpInfo.getPort());
        assertEquals("/", ftpInfo.getParent());
        assertEquals("test.txt", ftpInfo.getName());
        assertEquals("ftp://123.123.123.123/", ftpInfo.toUrl("/"));

        value = "ftp://123.123.123.123:21/test1/test.txt";
        ftpInfo = new FtpClient.FtpInfo(value, Constants.UTF_8);
        assertEquals("ftp://123.123.123.123/test1/test.txt", ftpInfo.toUrl());
        assertEquals("123.123.123.123:21", ftpInfo.getCacheKey());
        assertEquals("123.123.123.123", ftpInfo.getHost());
        assertEquals(21, ftpInfo.getPort());
        assertEquals("/test1", ftpInfo.getParent());
        assertEquals("test.txt", ftpInfo.getName());
        assertEquals("ftp://123.123.123.123/", ftpInfo.toUrl("/"));
        assertEquals("ftp://123.123.123.123/aaa/bbb/ccc.txt", ftpInfo.toUrl("/aaa//bbb/ccc.txt"));
        assertEquals("ftp://123.123.123.123/ccc.txt", ftpInfo.toUrl("/aaa/../ccc.txt"));

        value = "ftp://123.123.123.123/test test.txt";
        ftpInfo = new FtpClient.FtpInfo(value, Constants.UTF_8);
        assertEquals(value, ftpInfo.toUrl());
        assertEquals("123.123.123.123:21", ftpInfo.getCacheKey());
        assertEquals("123.123.123.123", ftpInfo.getHost());
        assertEquals(21, ftpInfo.getPort());
        assertEquals("/", ftpInfo.getParent());
        assertEquals("test test.txt", ftpInfo.getName());

        value = "ftp://123.123.123.123/テスト.txt";
        ftpInfo = new FtpClient.FtpInfo(value, Constants.UTF_8);
        assertEquals(value, ftpInfo.toUrl());
        assertEquals("123.123.123.123:21", ftpInfo.getCacheKey());
        assertEquals("123.123.123.123", ftpInfo.getHost());
        assertEquals(21, ftpInfo.getPort());
        assertEquals("/", ftpInfo.getParent());
        assertEquals("テスト.txt", ftpInfo.getName());

        value = "ftp://123.123.123.123/";
        ftpInfo = new FtpClient.FtpInfo(value, Constants.UTF_8);
        assertEquals(value, ftpInfo.toUrl());
        assertEquals("123.123.123.123:21", ftpInfo.getCacheKey());
        assertEquals("123.123.123.123", ftpInfo.getHost());
        assertEquals(21, ftpInfo.getPort());
        assertEquals("/", ftpInfo.getParent());
        assertNull(ftpInfo.getName());

        value = "ftp://123.123.123.123//";
        ftpInfo = new FtpClient.FtpInfo(value, Constants.UTF_8);
        assertEquals("ftp://123.123.123.123/", ftpInfo.toUrl());
        assertEquals("123.123.123.123:21", ftpInfo.getCacheKey());
        assertEquals("123.123.123.123", ftpInfo.getHost());
        assertEquals(21, ftpInfo.getPort());
        assertEquals("/", ftpInfo.getParent());
        assertNull(ftpInfo.getName());

        value = "ftp://testuser:testpass@123.123.123.123:21/test1/test.txt";
        ftpInfo = new FtpClient.FtpInfo(value, Constants.UTF_8);
        assertEquals("ftp://123.123.123.123/test1/test.txt", ftpInfo.toUrl());
        assertEquals("123.123.123.123:21", ftpInfo.getCacheKey());
        assertEquals("123.123.123.123", ftpInfo.getHost());
        assertEquals(21, ftpInfo.getPort());
        assertEquals("/test1", ftpInfo.getParent());
        assertEquals("test.txt", ftpInfo.getName());

        value = "ftp://123.123.123.123/path with spaces/file.txt";
        ftpInfo = new FtpClient.FtpInfo(value, Constants.UTF_8);
        assertEquals(value, ftpInfo.toUrl());
        assertEquals("123.123.123.123:21", ftpInfo.getCacheKey());
        assertEquals("123.123.123.123", ftpInfo.getHost());
        assertEquals(21, ftpInfo.getPort());
        assertEquals("/path with spaces", ftpInfo.getParent());
        assertEquals("file.txt", ftpInfo.getName());
    }

    @Test
    public void test_doHead_file() throws Exception {
        FtpServer server = null;
        try {
            String username = "testuser";
            String password = "testpass";
            server = startFtpServer(FTP_PORT, username, password);
            Map<String, Object> params = new HashMap<String, Object>();
            FtpAuthentication auth = new FtpAuthentication();
            auth.setUsername(username);
            auth.setPassword(password);
            params.put(FtpClient.FTP_AUTHENTICATIONS_PROPERTY, new FtpAuthentication[] { auth });
            ftpClient.setInitParameterMap(params);
            final ResponseData responseData = ftpClient.doHead("ftp://localhost:" + FTP_PORT + "/text1.txt");
            assertNotNull(responseData.getLastModified());
            assertTrue(responseData.getLastModified().getTime() < new Date().getTime());
            assertNull(responseData.getResponseBody());
        } finally {
            if (server != null) {
                server.stop();
            }
        }
    }

    /** A connection that the client keeps for the next request is used for the same server and user only. */
    @Test
    public void test_doGet_twoServers() throws Exception {
        final Path otherHome = Files.createTempDirectory("ftp-other-");
        Files.writeString(otherHome.resolve("other.txt"), "other server", StandardCharsets.UTF_8);
        FtpServer server = null;
        FtpServer otherServer = null;
        try {
            final String username = "testuser";
            final String password = "testpass";
            server = startFtpServer(FTP_PORT, username, password);
            otherServer = startFtpServer(FTP_PORT + 1, username, password, otherHome.toFile());
            final Map<String, Object> params = new HashMap<String, Object>();
            final FtpAuthentication auth = new FtpAuthentication();
            auth.setUsername(username);
            auth.setPassword(password);
            params.put(FtpClient.FTP_AUTHENTICATIONS_PROPERTY, new FtpAuthentication[] { auth });
            ftpClient.setInitParameterMap(params);
            try (ResponseData responseData = ftpClient.doGet("ftp://localhost:" + FTP_PORT + "/text1.txt")) {
                assertEquals(200, responseData.getHttpStatusCode());
            }
            try (ResponseData responseData = ftpClient.doGet("ftp://localhost:" + (FTP_PORT + 1) + "/other.txt")) {
                assertEquals(200, responseData.getHttpStatusCode());
                assertEquals("other server", new String(InputStreamUtil.getBytes(responseData.getResponseBody()), StandardCharsets.UTF_8));
            }
        } finally {
            if (server != null) {
                server.stop();
            }
            if (otherServer != null) {
                otherServer.stop();
            }
            Files.deleteIfExists(otherHome.resolve("other.txt"));
            Files.deleteIfExists(otherHome);
        }
    }

    /** A client that is closed and used again connects again, and does not take a client that was disconnected by the close. */
    @Test
    public void test_doGet_afterClose() throws Exception {
        FtpServer server = null;
        try {
            final String username = "testuser";
            final String password = "testpass";
            server = startFtpServer(FTP_PORT, username, password);
            final Map<String, Object> params = new HashMap<String, Object>();
            final FtpAuthentication auth = new FtpAuthentication();
            auth.setUsername(username);
            auth.setPassword(password);
            params.put(FtpClient.FTP_AUTHENTICATIONS_PROPERTY, new FtpAuthentication[] { auth });
            ftpClient.setInitParameterMap(params);
            try (ResponseData responseData = ftpClient.doGet("ftp://localhost:" + FTP_PORT + "/text1.txt")) {
                assertEquals(200, responseData.getHttpStatusCode());
            }
            ftpClient.close();
            assertEquals(0, ftpClient.ftpClientQueue.size());
            ftpClient.setInitParameterMap(params);
            try (ResponseData responseData = ftpClient.doGet("ftp://localhost:" + FTP_PORT + "/text1.txt")) {
                assertEquals(200, responseData.getHttpStatusCode());
            }
        } finally {
            if (server != null) {
                server.stop();
            }
        }
    }

    /** A HEAD request of a file leaves its connection to the server for the next request. */
    @Test
    public void test_doHead_file_keepsTheConnection() throws Exception {
        FtpServer server = null;
        try {
            final String username = "testuser";
            final String password = "testpass";
            server = startFtpServer(FTP_PORT, username, password);
            final Map<String, Object> params = new HashMap<String, Object>();
            final FtpAuthentication auth = new FtpAuthentication();
            auth.setUsername(username);
            auth.setPassword(password);
            params.put(FtpClient.FTP_AUTHENTICATIONS_PROPERTY, new FtpAuthentication[] { auth });
            ftpClient.setInitParameterMap(params);
            for (int i = 0; i < 3; i++) {
                ftpClient.doHead("ftp://localhost:" + FTP_PORT + "/text1.txt").close();
            }
            assertEquals(1, ((DefaultFtpServer) server).getServerContext().getFtpStatistics().getTotalLoginNumber());
        } finally {
            if (server != null) {
                server.stop();
            }
        }
    }

    /** A request that the server refuses closes its connection to the server. */
    @Test
    public void test_doGet_noParentDirectory_closesTheConnection() throws Exception {
        FtpServer server = null;
        try {
            final String username = "testuser";
            final String password = "testpass";
            server = startFtpServer(FTP_PORT, username, password);
            ftpClient.setInitParameterMap(authenticationParams(username, password));
            for (int i = 0; i < 3; i++) {
                try {
                    ftpClient.doGet("ftp://localhost:" + FTP_PORT + "/nodir/text1.txt").close();
                    fail();
                } catch (final CrawlingAccessException e) {
                    // expected
                }
            }
            assertEquals(0, waitForConnectionsToClose(server));
        } finally {
            if (server != null) {
                server.stop();
            }
        }
    }

    /** A login that the server refuses closes its connection to the server. */
    @Test
    public void test_doGet_loginFailure_closesTheConnection() throws Exception {
        FtpServer server = null;
        try {
            server = startFtpServer(FTP_PORT, "testuser", "testpass");
            ftpClient.setInitParameterMap(authenticationParams("testuser", "wrongpass"));
            for (int i = 0; i < 3; i++) {
                try {
                    ftpClient.doGet("ftp://localhost:" + FTP_PORT + "/text1.txt").close();
                    fail();
                } catch (final CrawlerLoginFailureException e) {
                    // expected
                }
            }
            assertEquals(0, waitForConnectionsToClose(server));
        } finally {
            if (server != null) {
                server.stop();
            }
        }
    }

    private Map<String, Object> authenticationParams(final String username, final String password) {
        final Map<String, Object> params = new HashMap<String, Object>();
        final FtpAuthentication auth = new FtpAuthentication();
        auth.setUsername(username);
        auth.setPassword(password);
        params.put(FtpClient.FTP_AUTHENTICATIONS_PROPERTY, new FtpAuthentication[] { auth });
        return params;
    }

    private int waitForConnectionsToClose(final FtpServer server) throws InterruptedException {
        final FtpStatistics statistics = ((DefaultFtpServer) server).getServerContext().getFtpStatistics();
        for (int i = 0; i < 40 && statistics.getCurrentConnectionNumber() > 0; i++) {
            Thread.sleep(50);
        }
        return statistics.getCurrentConnectionNumber();
    }

    @Test
    public void test_doHead_root_dir() throws Exception {
        FtpServer server = null;
        try {
            String username = "testuser";
            String password = "testpass";
            server = startFtpServer(FTP_PORT, username, password);
            Map<String, Object> params = new HashMap<String, Object>();
            FtpAuthentication auth = new FtpAuthentication();
            auth.setUsername(username);
            auth.setPassword(password);
            params.put(FtpClient.FTP_AUTHENTICATIONS_PROPERTY, new FtpAuthentication[] { auth });
            ftpClient.setInitParameterMap(params);
            final ResponseData responseData = ftpClient.doHead("ftp://localhost:" + FTP_PORT + "/");
            assertNull(responseData);
        } finally {
            if (server != null) {
                server.stop();
            }
        }
    }

    @Test
    public void test_doHead_dir1() throws Exception {
        FtpServer server = null;
        try {
            String username = "testuser";
            String password = "testpass";
            server = startFtpServer(FTP_PORT, username, password);
            Map<String, Object> params = new HashMap<String, Object>();
            FtpAuthentication auth = new FtpAuthentication();
            auth.setUsername(username);
            auth.setPassword(password);
            params.put(FtpClient.FTP_AUTHENTICATIONS_PROPERTY, new FtpAuthentication[] { auth });
            ftpClient.setInitParameterMap(params);
            final ResponseData responseData = ftpClient.doHead("ftp://localhost:" + FTP_PORT + "/dir1");
            assertNull(responseData);
        } finally {
            if (server != null) {
                server.stop();
            }
        }
    }

    @Test
    public void test_doGet_accessTimeoutTarget() {
        FtpClient client = new FtpClient() {
            @Override
            protected ResponseData getResponseData(final String uri, final boolean includeContent) {
                try {
                    Thread.sleep(2000);
                } catch (InterruptedException e) {
                    throw new CrawlingAccessException(e);
                }
                return null;
            }
        };
        client.setAccessTimeout(1);
        try {
            client.doGet("ftp://localhost/test.txt");
            fail();
        } catch (CrawlingAccessException e) {
            assertTrue(e.getCause() instanceof InterruptedException);
        }
    }

    @Test
    public void test_doHead_accessTimeoutTarget() {
        FtpClient client = new FtpClient() {
            @Override
            protected ResponseData getResponseData(final String uri, final boolean includeContent) {
                try {
                    Thread.sleep(2000);
                } catch (InterruptedException e) {
                    throw new CrawlingAccessException(e);
                }
                return new ResponseData();
            }
        };
        client.setAccessTimeout(1);
        try {
            client.doHead("ftp://localhost/test.txt");
            fail();
        } catch (CrawlingAccessException e) {
            assertTrue(e.getCause() instanceof InterruptedException);
        }
    }

    @Test
    public void test_directory_child_urls() throws Exception {
        // Test that childUri (not typo chileUri) is correctly used in directory listing
        FtpServer server = null;
        try {
            String username = "testuser";
            String password = "testpass";
            server = startFtpServer(FTP_PORT, username, password);
            Map<String, Object> params = new HashMap<String, Object>();
            FtpAuthentication auth = new FtpAuthentication();
            auth.setUsername(username);
            auth.setPassword(password);
            params.put(FtpClient.FTP_AUTHENTICATIONS_PROPERTY, new FtpAuthentication[] { auth });
            ftpClient.setInitParameterMap(params);

            try {
                ftpClient.doGet("ftp://localhost:" + FTP_PORT + "/dir1");
                fail();
            } catch (final ChildUrlsException e) {
                final Set<RequestData> urlSet = e.getChildUrlList();
                assertEquals(1, urlSet.size());
                String childUrl = urlSet.iterator().next().getUrl();
                assertTrue(childUrl.contains("dir1/test3.txt"));
                assertTrue(childUrl.matches(".*dir1/test3\\.txt"));
            }
        } finally {
            if (server != null) {
                server.stop();
            }
        }
    }

    @Test
    public void test_accessTimeout_null_safety() {
        // Test that accessTimeoutTask null check prevents NPE
        FtpClient client = new FtpClient() {
            @Override
            protected ResponseData getResponseData(final String uri, final boolean includeContent) {
                // Simulate quick completion before timeout
                ResponseData responseData = new ResponseData();
                responseData.setHttpStatusCode(200);
                return responseData;
            }
        };

        // Test with timeout set
        client.setAccessTimeout(10);
        try {
            ResponseData result = client.doGet("ftp://localhost/test.txt");
            assertNotNull(result);
            assertEquals(200, result.getHttpStatusCode());
        } catch (Exception e) {
            fail();
        }

        // Test without timeout (null accessTimeout)
        client.setAccessTimeout(null);
        try {
            ResponseData result = client.doGet("ftp://localhost/test.txt");
            assertNotNull(result);
            assertEquals(200, result.getHttpStatusCode());
        } catch (Exception e) {
            fail();
        }
    }

    @Test
    public void test_ftpInfo_toChildUrl() {
        // Test that toChildUrl method works correctly (used with childUri variable)
        FtpInfo ftpInfo = new FtpClient.FtpInfo("ftp://example.com/parent/", Constants.UTF_8);

        String childUrl1 = ftpInfo.toChildUrl("file.txt");
        assertEquals("ftp://example.com/parent/file.txt", childUrl1);

        String childUrl2 = ftpInfo.toChildUrl("subdir/file.txt");
        assertEquals("ftp://example.com/parent/subdir/file.txt", childUrl2);

        // Test that the method properly handles various child paths
        FtpInfo ftpInfo2 = new FtpClient.FtpInfo("ftp://example.com/test", Constants.UTF_8);
        String childUrl3 = ftpInfo2.toChildUrl("child.txt");
        assertEquals("ftp://example.com/test/child.txt", childUrl3);
    }

    @Test
    public void test_ftpInfo_withSquareBrackets() {
        // topic/2732: brackets in FTP URLs cause CrawlingAccessException
        // because FtpInfo only encodes % and space, not brackets.
        // This test documents the current behavior.
        String value = "ftp://123.123.123.123/data/[backup]/file.dat";
        try {
            FtpInfo ftpInfo = new FtpClient.FtpInfo(value, Constants.UTF_8);
            assertEquals("123.123.123.123", ftpInfo.getHost());
            assertEquals(21, ftpInfo.getPort());
            assertEquals("file.dat", ftpInfo.getName());
        } catch (CrawlingAccessException e) {
            // Expected: brackets are not encoded, causing URISyntaxException internally
            assertTrue(e.getMessage().contains("[backup]") || e.getMessage().contains("Invalid FTP URL"));
        }
    }

    @Test
    public void test_ftpInfo_withLiteralPercent() {
        String value = "ftp://123.123.123.123/files/100%done.txt";
        FtpInfo ftpInfo = new FtpClient.FtpInfo(value, Constants.UTF_8);
        assertEquals("123.123.123.123", ftpInfo.getHost());
        assertEquals(21, ftpInfo.getPort());
    }

    @Test
    public void test_ftpInfo_withAlreadyEncodedPercent() {
        String value = "ftp://123.123.123.123/path/my%20file.txt";
        FtpInfo ftpInfo = new FtpClient.FtpInfo(value, Constants.UTF_8);
        assertEquals("123.123.123.123", ftpInfo.getHost());
        assertEquals(21, ftpInfo.getPort());
        assertFalse(ftpInfo.getName().contains("%2520"));
    }

    @Test
    public void test_ftpInfo_withSpaceAndPercent() {
        String value = "ftp://123.123.123.123/100% done/file name.txt";
        FtpInfo ftpInfo = new FtpClient.FtpInfo(value, Constants.UTF_8);
        assertEquals("123.123.123.123", ftpInfo.getHost());
        assertEquals(21, ftpInfo.getPort());
        assertEquals("file name.txt", ftpInfo.getName());
    }

    @Test
    public void test_ftpInfo_errorMessageHasNoUserInfo() {
        try {
            new FtpClient.FtpInfo("http://crawluser:s3cr3tpw@123.123.123.123/", Constants.UTF_8);
            fail();
        } catch (CrawlingAccessException e) {
            assertFalse(e.getMessage().contains("s3cr3tpw"));
            assertFalse(e.getMessage().contains("crawluser"));
            assertTrue(e.getMessage().endsWith("for URI: http://123.123.123.123/"));
        }
    }

    /**
     * A link target is resolved against the directory that holds the link, and ".." does not go above the root. The
     * embedded server lists no symbolic links, so the listing entry is made here.
     */
    @Test
    public void test_updateResponseData_symbolicLinkTarget() {
        // the path of the link, its target and the path that the target leads to
        final String[][] links = { //
                { "/a/b/l", "../x", "/a/x" }, //
                { "/a/b/l", "../../x", "/x" }, //
                { "/a/b/l", "x", "/a/b/x" }, //
                { "/a/b/l", "./x", "/a/b/x" }, //
                { "/a/b/l", "/c/x", "/c/x" }, //
                { "/a/b/l", "../c/./d/../x", "/a/c/x" }, //
                { "/l", "../x", "/x" }, //
                { "/a/l", "../../x", "/x" }, //
                { "/a/l", "/../x", "/x" }, //
                { "/a/l", "..", "/" } };
        final String root = "ftp://localhost:" + FTP_PORT;
        final List<String> expected = new ArrayList<>();
        final List<String> actual = new ArrayList<>();
        for (final String[] link : links) {
            final String url = root + link[0];
            final FTPFile file = new FTPFile();
            file.setType(FTPFile.SYMBOLIC_LINK_TYPE);
            file.setName(url.substring(url.lastIndexOf('/') + 1));
            file.setLink(link[1]);
            final ResponseData responseData = new ResponseData();
            ftpClient.updateResponseData(url, true, responseData, new FTPClient(), new FtpInfo(url, Constants.UTF_8), file);
            expected.add(link[0] + " -> " + link[1] + " = " + root + link[2]);
            actual.add(link[0] + " -> " + link[1] + " = " + responseData.getRedirectLocation());
        }
        assertEquals(String.join("\n", expected), String.join("\n", actual));
    }

    /** "." and ".." are resolved within the path. */
    @Test
    @Timeout(value = 10, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    public void test_ftpInfo_dotSegments() {
        assertEquals("ftp://example.com/x", new FtpInfo("ftp://example.com/../x", Constants.UTF_8).toUrl());
        assertEquals("ftp://example.com/x", new FtpInfo("ftp://example.com/../../x", Constants.UTF_8).toUrl());
        assertEquals("ftp://example.com/a/ftp:/b", new FtpInfo("ftp://example.com/a/ftp:/b", Constants.UTF_8).toUrl());

        final FtpInfo directory = new FtpInfo("ftp://example.com/a/b", Constants.UTF_8);
        assertEquals("ftp://example.com/a/b", directory.toChildUrl("."));
        assertEquals("ftp://example.com/a", directory.toChildUrl(".."));
        assertEquals("ftp://example.com/x", directory.toChildUrl("../../../x"));

        final FtpInfo root = new FtpInfo("ftp://example.com/", Constants.UTF_8);
        assertEquals("ftp://example.com/", root.toChildUrl("."));
        assertEquals("ftp://example.com/", root.toChildUrl(".."));
        assertEquals("ftp://example.com/x", root.toChildUrl("../x"));
    }
}
