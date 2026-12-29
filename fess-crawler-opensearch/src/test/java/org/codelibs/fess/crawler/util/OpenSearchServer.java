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
package org.codelibs.fess.crawler.util;

import java.time.Duration;

import org.codelibs.fesen.client.HttpClient;
import org.codelibs.fesen.opensearch.common.settings.Settings;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

/**
 * The OpenSearch node of the tests, running in a container.
 *
 * <p>
 * The first {@link #start()} of a test run starts the container, every later
 * call shares it, and Testcontainers removes it when the run ends. Each call
 * deletes all indices, so a test starts with an empty node. Docker is required.
 * </p>
 */
public final class OpenSearchServer {

    /** Keep the tag in step with {@code opensearch.version} of fess-parent. */
    private static final String IMAGE = "public.ecr.aws/opensearchproject/opensearch:3.10.1";

    private static final int HTTP_PORT = 9200;

    private static GenericContainer<?> node;

    private OpenSearchServer() {
        // nothing
    }

    /**
     * Deletes all indices of the node, starting it if needed.
     *
     * @return the {@code host:port} the node is listening on
     */
    public static synchronized String start() {
        if (node == null) {
            final GenericContainer<?> container = new GenericContainer<>(DockerImageName.parse(IMAGE))//
                    .withEnv("discovery.type", "single-node")//
                    .withEnv("DISABLE_INSTALL_DEMO_CONFIG", "true")//
                    .withEnv("DISABLE_SECURITY_PLUGIN", "true")//
                    .withExposedPorts(HTTP_PORT)//
                    .waitingFor(Wait.forHttp("/_cluster/health?wait_for_status=yellow")
                            .forPort(HTTP_PORT)
                            .withStartupTimeout(Duration.ofMinutes(3)));
            container.start();
            node = container;
        }
        final String httpAddress = node.getHost() + ":" + node.getMappedPort(HTTP_PORT);
        try (HttpClient client = new HttpClient(Settings.builder().putList("http.hosts", httpAddress).build(), null)) {
            client.admin().indices().prepareDelete("_all").execute().actionGet();
        }
        return httpAddress;
    }
}
