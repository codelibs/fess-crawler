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
package org.codelibs.fess.crawler.service.impl;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntPredicate;

import org.codelibs.fess.crawler.entity.OpenSearchUrlQueue;
import org.codelibs.fess.crawler.exception.OpenSearchAccessException;
import org.dbflute.utflute.core.PlainTestCase;
import org.junit.jupiter.api.Test;

public class OpenSearchUrlQueueServiceDestroyTest extends PlainTestCase {

    private final List<String> attempted = new ArrayList<>();

    @Test
    public void test_destroy_restoresEveryWaitingUrl() {
        createService(i -> false, 10).destroy();

        assertEquals(10, attempted.size());
    }

    @Test
    public void test_destroy_keepsGoingAfterOccasionalFailures() {
        // two of every three inserts fail, so there are never three failures in a row
        createService(i -> i % 3 != 0, 10).destroy();

        assertEquals(10, attempted.size());
    }

    @Test
    public void test_destroy_givesUpWhenTheIndexIsNotWritable() {
        createService(i -> true, 10).destroy();

        assertEquals(3, attempted.size());
    }

    private OpenSearchUrlQueueService createService(final IntPredicate fails, final int size) {
        final OpenSearchUrlQueueService service = new OpenSearchUrlQueueService("test", "queue") {
            @Override
            public void insert(final OpenSearchUrlQueue urlQueue) {
                final int index = attempted.size();
                attempted.add(urlQueue.getUrl());
                if (fails.test(index)) {
                    throw new OpenSearchAccessException("read only");
                }
            }
        };
        for (int i = 0; i < size; i++) {
            final OpenSearchUrlQueue urlQueue = new OpenSearchUrlQueue();
            urlQueue.setSessionId("session");
            urlQueue.setUrl("http://example.com/" + i);
            service.getQueueHolder("session").waitingQueue.add(urlQueue);
        }
        return service;
    }
}
