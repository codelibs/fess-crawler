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

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

import org.codelibs.fess.crawler.container.StandardCrawlerContainer;
import org.codelibs.fess.crawler.exception.CrawlingAccessException;
import org.codelibs.fess.crawler.helper.impl.MimeTypeHelperImpl;
import org.dbflute.utflute.core.PlainTestCase;
import org.junit.jupiter.api.Test;

import com.google.auth.oauth2.ServiceAccountCredentials;
import com.google.cloud.NoCredentials;

/**
 * Docker-free tests for {@link GcsClient#init()}, which builds the storage client without any
 * network access. Tests that need a server live in {@link GcsClientTest}.
 */
public class GcsClientInitTest extends PlainTestCase {

    private static final String ENDPOINT = "http://localhost:4443";

    private GcsClient init(final String credentialsFile) {
        final StandardCrawlerContainer container = new StandardCrawlerContainer()//
                .singleton("mimeTypeHelper", MimeTypeHelperImpl.class)//
                .singleton("gcsClient", GcsClient.class);
        final GcsClient client = container.getComponent("gcsClient");
        final Map<String, Object> params = new HashMap<>();
        params.put("projectId", "test-project");
        params.put("endpoint", ENDPOINT);
        if (credentialsFile != null) {
            params.put("credentialsFile", credentialsFile);
        }
        client.setInitParameterMap(params);
        client.init();
        return client;
    }

    @Test
    public void test_init_endpointWithCredentialsFile() throws Exception {
        final Path file = Files.createTempFile("gcs", ".json");
        try {
            Files.writeString(file, createServiceAccountJson());
            final GcsClient client = init(file.toString());
            assertEquals(ENDPOINT, client.storage.getOptions().getHost());
            assertTrue(client.storage.getOptions().getCredentials() instanceof ServiceAccountCredentials);
        } finally {
            Files.delete(file);
        }
    }

    @Test
    public void test_init_endpointWithoutCredentialsFile() {
        final GcsClient client = init(null);
        assertEquals(ENDPOINT, client.storage.getOptions().getHost());
        assertTrue(client.storage.getOptions().getCredentials() instanceof NoCredentials);
    }

    @Test
    public void test_init_endpointWithMissingCredentialsFile() {
        try {
            init("/no/such/file.json");
            fail();
        } catch (final CrawlingAccessException e) {
            // expected: it must not connect anonymously instead
        }
    }

    private static String createServiceAccountJson() throws Exception {
        final KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        final String key = Base64.getEncoder().encodeToString(generator.generateKeyPair().getPrivate().getEncoded());
        return """
                {"type": "service_account", "client_id": "1", "client_email": "test@example.com", "private_key_id": "1",
                 "private_key": "-----BEGIN PRIVATE KEY-----\\n%s\\n-----END PRIVATE KEY-----\\n"}
                """.formatted(key);
    }
}
