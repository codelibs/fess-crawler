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
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;

import org.apache.ftpserver.DataConnectionConfigurationFactory;
import org.apache.ftpserver.FtpServer;
import org.apache.ftpserver.FtpServerFactory;
import org.apache.ftpserver.ftplet.DefaultFtplet;
import org.apache.ftpserver.ftplet.FtpException;
import org.apache.ftpserver.ftplet.FtpRequest;
import org.apache.ftpserver.ftplet.FtpSession;
import org.apache.ftpserver.ftplet.FtpletResult;
import org.apache.ftpserver.impl.DefaultFtpServer;
import org.apache.ftpserver.listener.ListenerFactory;
import org.apache.ftpserver.ssl.SslConfiguration;
import org.apache.ftpserver.ssl.SslConfigurationFactory;
import org.apache.ftpserver.usermanager.impl.BaseUser;
import org.codelibs.core.io.InputStreamUtil;
import org.codelibs.fess.crawler.container.StandardCrawlerContainer;
import org.codelibs.fess.crawler.entity.ResponseData;
import org.codelibs.fess.crawler.exception.ChildUrlsException;
import org.codelibs.fess.crawler.exception.CrawlingAccessException;
import org.codelibs.fess.crawler.helper.impl.MimeTypeHelperImpl;
import org.dbflute.utflute.core.PlainTestCase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;

/**
 * Tests for {@link FtpClient} over TLS.
 */
public class FtpsClientTest extends PlainTestCase {

    private static final String PASSWORD = "changeit";

    private static final String TRUST_STORE = "javax.net.ssl.trustStore";

    private static final String TRUST_STORE_PASSWORD = "javax.net.ssl.trustStorePassword";

    private static final String TRUST_STORE_TYPE = "javax.net.ssl.trustStoreType";

    private FtpClient ftpClient;

    private FtpServer server;

    private boolean passive = true;

    private Path dir;

    private final List<String> commands = new CopyOnWriteArrayList<>();

    private final Map<String, String> originalProperties = new HashMap<>();

    @Override
    protected void setUp(final TestInfo testInfo) throws Exception {
        super.setUp(testInfo);
        final StandardCrawlerContainer container = new StandardCrawlerContainer().singleton("mimeTypeHelper", MimeTypeHelperImpl.class)//
                .singleton("ftpClient", FtpClient.class);
        ftpClient = container.getComponent("ftpClient");
        dir = Files.createTempDirectory("ftps-test");
        Files.writeString(Files.createDirectory(dir.resolve("home")).resolve("text1.txt"), "test1");
    }

    @Override
    protected void tearDown(final TestInfo testInfo) throws Exception {
        ftpClient.close();
        if (server != null) {
            server.stop();
        }
        originalProperties.forEach((key, value) -> {
            if (value == null) {
                System.clearProperty(key);
            } else {
                System.setProperty(key, value);
            }
        });
        try (Stream<Path> paths = Files.walk(dir)) {
            paths.sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
        }
        super.tearDown(testInfo);
    }

    @Test
    public void test_untrustedCertificate_isRejected() throws Exception {
        startServer(createKeyStore("server", "dns:localhost"), null, true);

        assertRejected(null);
    }

    @Test
    public void test_untrustedCertificate_isRejected_withValid() throws Exception {
        startServer(createKeyStore("server", "dns:localhost"), null, true);

        assertRejected("valid");
    }

    @Test
    public void test_untrustedCertificate_isRejected_withNone() throws Exception {
        startServer(createKeyStore("server", "dns:localhost"), null, true);

        assertRejected("none");
    }

    @Test
    public void test_otherHostName_isRejected() throws Exception {
        final File keyStore = createKeyStore("server", "dns:ftp.example.com");
        trust(keyStore);
        startServer(keyStore, null, true);

        assertRejected(null);
        assertRejected("valid");
        assertRejected("none");
    }

    @Test
    public void test_trustedCertificate() throws Exception {
        final File keyStore = createKeyStore("server", "dns:localhost");
        trust(keyStore);
        startServer(keyStore, null, true);

        assertCrawlable(null);
    }

    // only the rejection is tested in explicit mode: the embedded server can miss a command that follows AUTH TLS
    @Test
    public void test_otherHostName_isRejected_explicit() throws Exception {
        final File keyStore = createKeyStore("server", "dns:ftp.example.com");
        trust(keyStore);
        startServer(keyStore, null, false);
        init(null, false);

        try {
            ftpClient.doGet(url("/text1.txt"));
            fail();
        } catch (final CrawlingAccessException e) {
            assertFalse(commands.contains("USER"));
            assertFalse(commands.contains("PASS"));
        }
    }

    @Test
    public void test_trustedCertificate_activeMode() throws Exception {
        final File keyStore = createKeyStore("server", "dns:localhost");
        trust(keyStore);
        startServer(keyStore, null, true);
        passive = false;

        assertCrawlable(null);
    }

    @Test
    public void test_untrustedCertificate_isAccepted_withAll() throws Exception {
        startServer(createKeyStore("server", "dns:ftp.example.com"), null, true);

        assertCrawlable("all");
    }

    @Test
    public void test_dataConnection_otherHostName_isRejected() throws Exception {
        final File keyStore = createKeyStore("server", "dns:localhost");
        final File dataKeyStore = createKeyStore("data", "dns:ftp.example.com");
        trust(keyStore, dataKeyStore);
        startServer(keyStore, dataKeyStore, true);
        init(null, true);

        try {
            ftpClient.doGet(url("/text1.txt"));
            fail();
        } catch (final CrawlingAccessException e) {
            assertTrue(commands.contains("PASS"));
        }
    }

    private void assertRejected(final String trustManager) {
        ftpClient.close();
        commands.clear();
        init(trustManager, true);
        try {
            ftpClient.doGet(url("/text1.txt"));
            fail();
        } catch (final CrawlingAccessException e) {
            // no credentials were sent
            assertEquals(List.of(), commands);
        }
    }

    private void assertCrawlable(final String trustManager) throws IOException {
        init(trustManager, true);

        try {
            ftpClient.doGet(url("/"));
            fail();
        } catch (final ChildUrlsException e) {
            assertEquals(List.of(url("/text1.txt")), e.getChildUrlList().stream().map(r -> r.getUrl()).toList());
        }
        final ResponseData responseData = ftpClient.doGet(url("/text1.txt"));
        assertEquals(200, responseData.getHttpStatusCode());
        try (InputStream in = responseData.getResponseBody()) {
            assertEquals("test1", new String(InputStreamUtil.getBytes(in), StandardCharsets.UTF_8));
        }
        assertTrue(commands.indexOf("PBSZ 0") >= 0);
        assertTrue(commands.indexOf("PROT P") > commands.indexOf("PBSZ 0"));
        assertTrue(commands.indexOf("RETR") > commands.indexOf("PROT P"));
    }

    private void init(final String trustManager, final boolean implicit) {
        final FtpAuthentication auth = new FtpAuthentication();
        auth.setUsername("testuser");
        auth.setPassword("testpass");
        final Map<String, Object> params = new HashMap<>();
        params.put(FtpClient.FTP_AUTHENTICATIONS_PROPERTY, new FtpAuthentication[] { auth });
        params.put("isImplicit", Boolean.toString(implicit));
        params.put("enterLocalPassiveMode", Boolean.toString(passive));
        if (trustManager != null) {
            params.put("trustManager", trustManager);
        }
        ftpClient.setInitParameterMap(params);
    }

    private String url(final String path) {
        return "ftp://localhost:" + ((DefaultFtpServer) server).getListener("default").getPort() + path;
    }

    private void startServer(final File keyStore, final File dataKeyStore, final boolean implicit) throws FtpException {
        final ListenerFactory listenerFactory = new ListenerFactory();
        listenerFactory.setPort(0);
        listenerFactory.setSslConfiguration(createSslConfiguration(keyStore));
        listenerFactory.setImplicitSsl(implicit);
        if (dataKeyStore != null) {
            final DataConnectionConfigurationFactory dataFactory = new DataConnectionConfigurationFactory();
            dataFactory.setSslConfiguration(createSslConfiguration(dataKeyStore));
            listenerFactory.setDataConnectionConfiguration(dataFactory.createDataConnectionConfiguration());
        }

        final FtpServerFactory factory = new FtpServerFactory();
        factory.addListener("default", listenerFactory.createListener());
        factory.getFtplets().put("record", new DefaultFtplet() {
            @Override
            public FtpletResult beforeCommand(final FtpSession session, final FtpRequest request) {
                final String command = request.getCommand();
                commands.add("PBSZ".equals(command) || "PROT".equals(command) ? command + " " + request.getArgument() : command);
                return FtpletResult.DEFAULT;
            }
        });
        final BaseUser user = new BaseUser();
        user.setName("testuser");
        user.setPassword("testpass");
        user.setHomeDirectory(dir.resolve("home").toString());
        factory.getUserManager().save(user);

        server = factory.createServer();
        server.start();
    }

    private SslConfiguration createSslConfiguration(final File keyStore) {
        final SslConfigurationFactory factory = new SslConfigurationFactory();
        factory.setKeystoreFile(keyStore);
        factory.setKeystorePassword(PASSWORD);
        factory.setKeystoreType("PKCS12");
        return factory.createSslConfiguration();
    }

    private File createKeyStore(final String name, final String subjectAlternativeName) throws Exception {
        final File file = dir.resolve(name + ".p12").toFile();
        final Process process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "keytool").toString(), "-genkeypair",
                "-keystore", file.getAbsolutePath(), "-storetype", "PKCS12", "-storepass", PASSWORD, "-alias", name, "-keyalg", "RSA",
                "-keysize", "2048", "-validity", "2", "-dname", "CN=" + name, "-ext", "SAN=" + subjectAlternativeName)
                        .redirectErrorStream(true)
                        .start();
        process.getInputStream().readAllBytes();
        assertEquals(Integer.valueOf(0), Integer.valueOf(process.waitFor()));
        return file;
    }

    /**
     * Adds the certificates to the trust store of the JVM. The default ones stay trusted for the tests running in parallel.
     */
    private void trust(final File... keyStores) throws Exception {
        final KeyStore trustStore = KeyStore.getInstance(KeyStore.getDefaultType());
        try (InputStream in = new FileInputStream(Path.of(System.getProperty("java.home"), "lib", "security", "cacerts").toFile())) {
            trustStore.load(in, PASSWORD.toCharArray());
        }
        for (final File file : keyStores) {
            final KeyStore keyStore = KeyStore.getInstance(file, PASSWORD.toCharArray());
            final String alias = keyStore.aliases().nextElement();
            trustStore.setCertificateEntry("ftps-test-" + alias, keyStore.getCertificate(alias));
        }
        final Path path = dir.resolve("truststore");
        try (OutputStream out = Files.newOutputStream(path)) {
            trustStore.store(out, PASSWORD.toCharArray());
        }
        setProperty(TRUST_STORE, path.toString());
        setProperty(TRUST_STORE_PASSWORD, PASSWORD);
        setProperty(TRUST_STORE_TYPE, trustStore.getType());
    }

    private void setProperty(final String key, final String value) {
        originalProperties.put(key, System.getProperty(key));
        System.setProperty(key, value);
    }
}
