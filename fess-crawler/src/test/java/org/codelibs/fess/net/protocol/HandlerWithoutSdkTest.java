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
package org.codelibs.fess.net.protocol;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;

import org.dbflute.utflute.core.PlainTestCase;
import org.junit.jupiter.api.Test;

/**
 * Fess leaves the storage SDKs out of its distribution and still inspects the fields of every handler class at
 * startup, which links the class. Doing that must not need the SDKs.
 */
public class HandlerWithoutSdkTest extends PlainTestCase {

    @Test
    public void test_s3HandlerLinksWithoutSdk() throws Exception {
        assertNotNull(fieldsWithoutSdk("org.codelibs.fess.net.protocol.s3.Handler"));
    }

    @Test
    public void test_gcsHandlerLinksWithoutSdk() throws Exception {
        assertNotNull(fieldsWithoutSdk("org.codelibs.fess.net.protocol.gcs.Handler"));
    }

    private static Field[] fieldsWithoutSdk(final String className) throws ClassNotFoundException {
        return Class.forName(className, true, new NoSdkClassLoader(HandlerWithoutSdkTest.class.getClassLoader())).getDeclaredFields();
    }

    /** Defines the protocol classes itself, so that what they refer to is looked up without the SDKs. */
    private static class NoSdkClassLoader extends ClassLoader {

        NoSdkClassLoader(final ClassLoader parent) {
            super(parent);
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            if (name.startsWith("software.amazon.awssdk.") || name.startsWith("com.google.cloud.")) {
                throw new ClassNotFoundException(name);
            }
            if (!name.startsWith("org.codelibs.fess.net.protocol.")) {
                return super.loadClass(name, resolve);
            }
            final Class<?> loaded = findLoadedClass(name);
            if (loaded != null) {
                return loaded;
            }
            try (InputStream in = getParent().getResourceAsStream(name.replace('.', '/') + ".class")) {
                if (in == null) {
                    throw new ClassNotFoundException(name);
                }
                final byte[] bytes = in.readAllBytes();
                return defineClass(name, bytes, 0, bytes.length);
            } catch (final IOException e) {
                throw new ClassNotFoundException(name, e);
            }
        }
    }
}
