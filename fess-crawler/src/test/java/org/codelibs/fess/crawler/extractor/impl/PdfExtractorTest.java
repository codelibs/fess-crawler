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
package org.codelibs.fess.crawler.extractor.impl;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;
import org.codelibs.core.io.CloseableUtil;
import org.codelibs.core.io.ResourceUtil;
import org.codelibs.fess.crawler.container.StandardCrawlerContainer;
import org.codelibs.fess.crawler.entity.ExtractData;
import org.codelibs.fess.crawler.exception.CrawlerSystemException;
import org.codelibs.fess.crawler.exception.ExtractException;
import org.codelibs.fess.crawler.exception.MaxLengthExceededException;
import org.codelibs.fess.crawler.extractor.ExtractorFactory;
import org.codelibs.fess.crawler.helper.impl.MimeTypeHelperImpl;
import org.dbflute.utflute.core.PlainTestCase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;

/**
 * @author shinsuke
 *
 */
public class PdfExtractorTest extends PlainTestCase {
    private static final Logger logger = LogManager.getLogger(PdfExtractorTest.class);

    public PdfExtractor pdfExtractor;

    private PdfExtractor pdfExtractorForPdfPassword;

    @Override
    protected void setUp(final TestInfo testInfo) throws Exception {
        super.setUp(testInfo);
        StandardCrawlerContainer container = new StandardCrawlerContainer();
        container.singleton("pdfExtractor", PdfExtractor.class)//
                .singleton("pdfExtractorForPdfPassword", PdfExtractor.class)//
                .singleton("mimeTypeHelper", MimeTypeHelperImpl.class)//
                .singleton("tikaExtractor", TikaExtractor.class)//
                .<ExtractorFactory> singleton("extractorFactory", ExtractorFactory.class, factory -> {
                    TikaExtractor tikaExtractor = container.getComponent("tikaExtractor");
                    PdfExtractor pdfExtractor = container.getComponent("pdfExtractor");
                    factory.addExtractor("text/plain", tikaExtractor);
                    factory.addExtractor("text/html", tikaExtractor);
                    factory.addExtractor("application/pdf", pdfExtractor);
                });
        pdfExtractor = container.getComponent("pdfExtractor");
        pdfExtractorForPdfPassword = container.getComponent("pdfExtractorForPdfPassword");
        pdfExtractorForPdfPassword.addPassword(".*test_.*.pdf", "word");
    }

    @Test
    public void test_getText() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/test.pdf");
        final ExtractData extractData = pdfExtractor.getText(in, null);
        final String content = extractData.getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
        assertEquals("Writer", extractData.getValues("Creator")[0]);
        assertEquals("OpenOffice.org 3.0", extractData.getValues("Producer")[0]);
        assertEquals("D:20090627222631+09'00'", extractData.getValues("CreationDate")[0]);
    }

    @Test
    public void test_getText_pass() {
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/test_pass.pdf");
        final Map<String, String> params = new HashMap<String, String>();
        params.put(ExtractData.URL, "http://example.com/test_pass.pdf");
        final String content = pdfExtractorForPdfPassword.getText(in, params).getContent();
        CloseableUtil.closeQuietly(in);
        logger.info(content);
        assertTrue(content.contains("テスト"));
    }

    @Test
    public void test_getText_encryptedWithoutPassword() {
        final Map<String, String> params = new HashMap<String, String>();
        params.put(ExtractData.URL, "http://example.com/test_pass.pdf");
        final ExtractException e = getTextFailure(pdfExtractor, "extractor/test_pass.pdf", params);
        assertEquals("Failed to load PDF: the PDF is encrypted and no password is configured for it.", e.getMessage());
        assertTrue(e.getCause() instanceof InvalidPasswordException);
    }

    @Test
    public void test_getText_encryptedWithWrongPassword() {
        final Map<String, String> params = new HashMap<String, String>();
        params.put(ExtractData.URL, "http://example.com/test_pass.pdf");
        params.put(ExtractData.FILE_PASSWORDS, "{\".*test_pass.pdf\":\"wrong\"}");
        final ExtractException e = getTextFailure(pdfExtractor, "extractor/test_pass.pdf", params);
        assertEquals("Failed to load PDF: the PDF is encrypted and the configured password is incorrect.", e.getMessage());
        assertFalse(e.getMessage().contains("wrong"));
        assertTrue(e.getCause() instanceof InvalidPasswordException);
    }

    @Test
    public void test_getText_brokenPdf() {
        final ExtractException e;
        try {
            pdfExtractor.getText(new ByteArrayInputStream("This is not a PDF.".getBytes(StandardCharsets.UTF_8)), null);
            fail();
            return;
        } catch (final ExtractException ex) {
            e = ex;
        }
        assertEquals("Failed to load PDF.", e.getMessage());
        assertFalse(e.getCause() instanceof InvalidPasswordException);
    }

    private ExtractException getTextFailure(final PdfExtractor extractor, final String path, final Map<String, String> params) {
        final InputStream in = ResourceUtil.getResourceAsStream(path);
        try {
            extractor.getText(in, params);
            fail();
            return null;
        } catch (final ExtractException e) {
            return e;
        } finally {
            CloseableUtil.closeQuietly(in);
        }
    }

    @Test
    public void test_getText_null() {
        try {
            pdfExtractor.getText(null, null);
            fail();
        } catch (final CrawlerSystemException e) {
            // NOP
        }
    }

    @Test
    public void test_getPassword_null() {
        String url;
        String resourceName;
        HashMap<String, String> params = new HashMap<>();

        url = null;
        resourceName = null;
        params.put(ExtractData.URL, url);
        params.put(ExtractData.RESOURCE_NAME_KEY, resourceName);
        assertNull(pdfExtractor.getPassword(params));

        url = "http://test.com/hoge1.pdf";
        resourceName = null;
        params.put(ExtractData.URL, url);
        params.put(ExtractData.RESOURCE_NAME_KEY, resourceName);
        assertNull(pdfExtractor.getPassword(params));

        url = "http://test.com/hoge1.pdf";
        resourceName = "hoge2.pdf";
        params.put(ExtractData.URL, url);
        params.put(ExtractData.RESOURCE_NAME_KEY, resourceName);
        assertNull(pdfExtractor.getPassword(params));

        url = null;
        resourceName = "hoge2.pdf";
        params.put(ExtractData.URL, url);
        params.put(ExtractData.RESOURCE_NAME_KEY, resourceName);
        assertNull(pdfExtractor.getPassword(params));
    }

    @Test
    public void test_getPassword() {
        String url;
        String resourceName;
        pdfExtractor.addPassword(".*hoge1.pdf", "password");
        pdfExtractor.addPassword("fuga.pdf", "PASSWORD");
        HashMap<String, String> params = new HashMap<>();

        url = null;
        resourceName = null;
        params.put(ExtractData.URL, url);
        params.put(ExtractData.RESOURCE_NAME_KEY, resourceName);
        assertNull(pdfExtractor.getPassword(params));

        url = "http://test.com/hoge1.pdf";
        resourceName = null;
        params.put(ExtractData.URL, url);
        params.put(ExtractData.RESOURCE_NAME_KEY, resourceName);
        assertEquals("password", pdfExtractor.getPassword(params));

        url = "http://test.com/hoge1.pdf";
        resourceName = "hoge2.pdf";
        params.put(ExtractData.URL, url);
        params.put(ExtractData.RESOURCE_NAME_KEY, resourceName);
        assertEquals("password", pdfExtractor.getPassword(params));

        url = null;
        resourceName = "hoge2.pdf";
        params.put(ExtractData.URL, url);
        params.put(ExtractData.RESOURCE_NAME_KEY, resourceName);
        assertNull(pdfExtractor.getPassword(params));

        url = null;
        resourceName = "hoge1.pdf";
        params.put(ExtractData.URL, url);
        params.put(ExtractData.RESOURCE_NAME_KEY, resourceName);
        assertEquals("password", pdfExtractor.getPassword(params));

        url = "http://test.com/fuga.pdf";
        resourceName = null;
        params.put(ExtractData.URL, url);
        params.put(ExtractData.RESOURCE_NAME_KEY, resourceName);
        assertNull(pdfExtractor.getPassword(params));

        url = null;
        resourceName = "fuga.pdf";
        params.put(ExtractData.URL, url);
        params.put(ExtractData.RESOURCE_NAME_KEY, resourceName);
        assertEquals("PASSWORD", pdfExtractor.getPassword(params));
    }

    @Test
    public void test_getPassword_json() {
        String url;
        Map<String, String> params = new HashMap<>();
        params.put(ExtractData.FILE_PASSWORDS, "{\".*hoge1.pdf\":\"password\",\"fuga.pdf\":\"PASSWORD\"}");

        url = null;
        params.put(ExtractData.URL, url);
        assertNull(pdfExtractor.getPassword(params));

        url = "http://test.com/hoge1.pdf";
        params.put(ExtractData.URL, url);
        assertEquals("password", pdfExtractor.getPassword(params));

        url = "http://test.com/hoge1.pdf";
        params.put(ExtractData.URL, url);
        assertEquals("password", pdfExtractor.getPassword(params));

        url = "http://test.com/fuga.pdf";
        params.put(ExtractData.URL, url);
        assertNull(pdfExtractor.getPassword(params));
    }

    /**
     * A {@link PDFTextStripper} that blocks until interrupted, used to simulate a
     * PDFBox call that does not finish within the configured timeout.
     */
    private static class SleepingStripper extends PDFTextStripper {
        private final long sleepMs;
        private final AtomicReference<Boolean> interrupted = new AtomicReference<>(Boolean.FALSE);

        SleepingStripper(final long sleepMs) throws IOException {
            super();
            this.sleepMs = sleepMs;
        }

        @Override
        public void writeText(final PDDocument doc, final Writer outputStream) throws IOException {
            try {
                Thread.sleep(sleepMs);
            } catch (final InterruptedException e) {
                interrupted.set(Boolean.TRUE);
                Thread.currentThread().interrupt();
                throw new IOException("interrupted", e);
            }
        }

        boolean wasInterrupted() {
            return Boolean.TRUE.equals(interrupted.get());
        }
    }

    @Test
    public void test_extractionTimeout_throwsExtractException() {
        final SleepingStripper sleepingStripper;
        try {
            sleepingStripper = new SleepingStripper(60_000L);
        } catch (final IOException e) {
            throw new AssertionError("Failed to construct SleepingStripper: " + e.getMessage(), e);
        }

        final PdfExtractor slowExtractor = new PdfExtractor() {
            @Override
            protected PDFTextStripper createStripper() throws IOException {
                return sleepingStripper;
            }
        };
        slowExtractor.setTimeout(100L);
        slowExtractor.setCancelGracePeriodMs(2000L);

        final InputStream in = ResourceUtil.getResourceAsStream("extractor/test.pdf");
        ExtractException caught = null;
        try {
            slowExtractor.getText(in, null);
        } catch (final ExtractException e) {
            caught = e;
        } finally {
            CloseableUtil.closeQuietly(in);
        }
        assertNotNull(caught);
        final String msg = caught.getMessage();
        assertNotNull(msg);
        assertTrue(msg.contains("PDFBox"));
        assertTrue(msg.contains("100"));

        // The worker should have been interrupted by future.cancel(true).
        assertTrue(sleepingStripper.wasInterrupted());
    }

    @Test
    public void test_extractionCancellation_releasesThread() {
        final SleepingStripper sleepingStripper;
        try {
            sleepingStripper = new SleepingStripper(60_000L);
        } catch (final IOException e) {
            throw new AssertionError("Failed to construct SleepingStripper: " + e.getMessage(), e);
        }

        final AtomicReference<Boolean> useSleeping = new AtomicReference<>(Boolean.TRUE);
        final PdfExtractor extractor = new PdfExtractor() {
            @Override
            protected PDFTextStripper createStripper() throws IOException {
                if (Boolean.TRUE.equals(useSleeping.get())) {
                    return sleepingStripper;
                }
                return super.createStripper();
            }
        };
        extractor.setTimeout(200L);
        extractor.setCancelGracePeriodMs(2000L);

        // First call should time out and cancel cleanly.
        final InputStream in1 = ResourceUtil.getResourceAsStream("extractor/test.pdf");
        ExtractException firstError = null;
        try {
            extractor.getText(in1, null);
        } catch (final ExtractException expected) {
            firstError = expected;
        } finally {
            CloseableUtil.closeQuietly(in1);
        }
        assertNotNull(firstError);

        // Second call (using a normal stripper, generous timeout) on the same instance
        // must succeed, proving the executor was shut down and no resources are leaking.
        useSleeping.set(Boolean.FALSE);
        extractor.setTimeout(30_000L);
        final InputStream in2 = ResourceUtil.getResourceAsStream("extractor/test.pdf");
        try {
            final ExtractData data = extractor.getText(in2, null);
            assertNotNull(data);
            assertNotNull(data.getContent());
            assertTrue(data.getContent().contains("テスト"));
        } finally {
            CloseableUtil.closeQuietly(in2);
        }
    }

    @Test
    public void test_extractionInterrupt_propagates() throws Exception {
        final SleepingStripper sleepingStripper = new SleepingStripper(60_000L);
        final PdfExtractor extractor = new PdfExtractor() {
            @Override
            protected PDFTextStripper createStripper() throws IOException {
                return sleepingStripper;
            }
        };
        extractor.setTimeout(30_000L);
        extractor.setCancelGracePeriodMs(2000L);

        final AtomicReference<Throwable> caught = new AtomicReference<>();
        final AtomicReference<Boolean> interruptFlagAfter = new AtomicReference<>(Boolean.FALSE);
        final Thread runner = new Thread(() -> {
            final InputStream in = ResourceUtil.getResourceAsStream("extractor/test.pdf");
            try {
                extractor.getText(in, null);
            } catch (final Throwable t) {
                caught.set(t);
            } finally {
                interruptFlagAfter.set(Thread.currentThread().isInterrupted());
                CloseableUtil.closeQuietly(in);
            }
        }, "pdf-interrupt-test");
        runner.setDaemon(true);
        runner.start();

        // Give the runner time to enter Future.get(...).
        Thread.sleep(500L);
        runner.interrupt();
        runner.join(10_000L);

        assertFalse(runner.isAlive());
        final Throwable t = caught.get();
        assertNotNull(t);
        assertTrue(t instanceof ExtractException);
        assertTrue(Boolean.TRUE.equals(interruptFlagAfter.get()));
    }

    @Test
    public void test_getText_truncatesAtMaxTextLength() {
        // extractor/test.pdf's full extracted text is "テスト\n" (4 chars); cap below that to
        // force truncation deterministically.
        pdfExtractor.setMaxTextLength(2);
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/test.pdf");
        final ExtractData extractData = pdfExtractor.getText(in, null);
        CloseableUtil.closeQuietly(in);

        assertTrue(extractData.getContent().length() <= 2);
        final String[] truncated = extractData.getValues("truncated");
        assertNotNull(truncated);
        assertEquals("true", truncated[0]);
        final String[] maxLen = extractData.getValues("maxTextLength");
        assertNotNull(maxLen);
        assertEquals("2", maxLen[0]);
        // Metadata extraction runs independently of the bounded text writer and must still
        // populate normally even though the page text was truncated.
        assertEquals("Writer", extractData.getValues("Creator")[0]);
    }

    @Test
    public void test_getText_maxTextLengthDoesNotAffectNormalInput() {
        // Default maxTextLength (unlimited) must not change output for the existing fixture.
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/test.pdf");
        final ExtractData extractData = pdfExtractor.getText(in, null);
        CloseableUtil.closeQuietly(in);
        assertTrue(extractData.getContent().contains("テスト"));
        assertNull(extractData.getValues("truncated"));
    }

    @Test
    public void test_getText_maxContentLength_rejectsOversizedInput() {
        // extractor/test.pdf is ~3.5KB, far larger than the 10-byte cap, so the spool to the
        // temp file must be rejected with MaxLengthExceededException before it grows unbounded.
        pdfExtractor.setMaxContentLength(10);
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/test.pdf");
        try {
            pdfExtractor.getText(in, null);
            fail();
        } catch (final MaxLengthExceededException e) {
            assertTrue(e.getMessage().contains("input size exceeded limit"));
        } finally {
            CloseableUtil.closeQuietly(in);
        }
    }

    @Test
    public void test_getText_maxContentLength_underCapExtractsNormally() {
        // A cap larger than test.pdf's size must not change extraction.
        pdfExtractor.setMaxContentLength(10_000_000);
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/test.pdf");
        final ExtractData extractData = pdfExtractor.getText(in, null);
        CloseableUtil.closeQuietly(in);
        assertTrue(extractData.getContent().contains("テスト"));
        assertNull(extractData.getValues("truncated"));
    }

    @Test
    public void test_boundedTextWriter_capsOutputRegardlessOfWriteVolume() {
        // Directly exercise the writer used to bound PDFTextStripper's output: even when far
        // more than the cap is written (simulating a huge/hostile PDF), the internal buffer
        // must never exceed maxLength, proving heap use is bounded independent of source size.
        final PdfExtractor.BoundedTextWriter writer = new PdfExtractor.BoundedTextWriter(1000);
        final char[] chunk = new char[8192];
        java.util.Arrays.fill(chunk, 'x');
        for (int i = 0; i < 2000; i++) {
            writer.write(chunk, 0, chunk.length);
        }
        assertTrue(writer.isTruncated());
        assertEquals(1000, writer.getContent().length());
    }

    @Test
    public void test_boundedTextWriter_unlimitedByDefaultConvention() {
        // maxLength <= 0 disables the limit, matching the maxTextLength convention used by
        // TextExtractor/MarkdownExtractor/JsonExtractor.
        final PdfExtractor.BoundedTextWriter writer = new PdfExtractor.BoundedTextWriter(0);
        final String text = "Hello, world!";
        writer.write(text.toCharArray(), 0, text.length());
        assertFalse(writer.isTruncated());
        assertEquals(text, writer.getContent());
    }

    @Test
    public void test_getText_spooledTempFileIsDeletedAfterExtraction() throws Exception {
        final java.util.Set<String> before = listPdfExtractorTempFiles();
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/test.pdf");
        try {
            final ExtractData extractData = pdfExtractor.getText(in, null);
            assertNotNull(extractData);
        } finally {
            CloseableUtil.closeQuietly(in);
        }

        // FileUtil.deleteInBackground is asynchronous (TimeoutManager polls at ~1s cadence),
        // so poll for up to ~5s for the spool file to disappear.
        final long deadline = System.currentTimeMillis() + 5_000L;
        java.util.Set<String> leaked = listPdfExtractorTempFiles();
        leaked.removeAll(before);
        while (!leaked.isEmpty() && System.currentTimeMillis() < deadline) {
            Thread.sleep(100L);
            leaked = listPdfExtractorTempFiles();
            leaked.removeAll(before);
        }
        org.junit.jupiter.api.Assertions.assertTrue(leaked.isEmpty(),
                "spooled temp file must be deleted after extraction, leaked=" + leaked);
    }

    private static java.util.Set<String> listPdfExtractorTempFiles() {
        final File dir = org.apache.commons.lang3.SystemUtils.getJavaIoTmpDir();
        final File[] files = dir.listFiles((d, name) -> name.startsWith("pdfExtractor-") && name.endsWith(".pdf"));
        final java.util.Set<String> names = new java.util.HashSet<>();
        if (files != null) {
            for (final File f : files) {
                names.add(f.getName());
            }
        }
        return names;
    }

    @Test
    public void test_getText_fallback_blankPdf() throws Exception {
        final AtomicReference<Map<String, String>> fallbackParams = new AtomicReference<>();
        pdfExtractor.setFallbackExtractor((in, params) -> {
            fallbackParams.set(params);
            return new ExtractData("ocr text");
        });
        final Map<String, String> params = new HashMap<>();
        params.put(ExtractData.URL, "http://example.com/scanned.pdf");
        final ExtractData extractData = pdfExtractor.getText(new java.io.ByteArrayInputStream(createBlankPdf()), params);
        assertEquals("ocr text", extractData.getContent());
        assertEquals("blank", extractData.getValues("Title")[0]);
        assertEquals("http://example.com/scanned.pdf", fallbackParams.get().get(ExtractData.URL));
    }

    @Test
    public void test_getText_fallback_textPdf() {
        pdfExtractor.setFallbackExtractor((in, params) -> {
            throw new AssertionError("fallback must not be called");
        });
        final InputStream in = ResourceUtil.getResourceAsStream("extractor/test.pdf");
        try {
            assertTrue(pdfExtractor.getText(in, null).getContent().contains("テスト"));
        } finally {
            CloseableUtil.closeQuietly(in);
        }
    }

    @Test
    public void test_getText_fallback_failure() throws Exception {
        pdfExtractor.setFallbackExtractor((in, params) -> {
            throw new ExtractException("OCR failed");
        });
        final ExtractData extractData = pdfExtractor.getText(new java.io.ByteArrayInputStream(createBlankPdf()), null);
        assertTrue(extractData.getContent().isBlank());
        assertEquals("blank", extractData.getValues("Title")[0]);
    }

    @Test
    public void test_getText_noFallback_blankPdf() throws Exception {
        final ExtractData extractData = pdfExtractor.getText(new java.io.ByteArrayInputStream(createBlankPdf()), null);
        assertTrue(extractData.getContent().isBlank());
    }

    @Test
    public void test_getText_fallback_maxTextLength() throws Exception {
        pdfExtractor.setMaxTextLength(3);
        pdfExtractor.setFallbackExtractor((in, params) -> new ExtractData("ocr text"));
        final ExtractData extractData = pdfExtractor.getText(new java.io.ByteArrayInputStream(createBlankPdf()), null);
        assertEquals("ocr", extractData.getContent());
        assertEquals("true", extractData.getValues("truncated")[0]);
        assertEquals("3", extractData.getValues("maxTextLength")[0]);
    }

    @Test
    public void test_getText_fallback_blankPagesWithAttachment() throws Exception {
        pdfExtractor.setFallbackExtractor((in, params) -> new ExtractData("ocr text and attached text"));
        final ExtractData extractData =
                pdfExtractor.getText(new java.io.ByteArrayInputStream(createBlankPdfWithAttachment("attached text")), null);
        assertEquals("ocr text and attached text", extractData.getContent());
    }

    @Test
    public void test_getText_fallback_blankPagesWithAttachment_blankResult() throws Exception {
        pdfExtractor.setFallbackExtractor((in, params) -> new ExtractData(""));
        final ExtractData extractData =
                pdfExtractor.getText(new java.io.ByteArrayInputStream(createBlankPdfWithAttachment("attached text")), null);
        assertEquals("attached text", extractData.getContent().trim());
    }

    @Test
    public void test_getText_fallback_blankPagesWithAttachment_failure() throws Exception {
        pdfExtractor.setMaxTextLength(3);
        pdfExtractor.setFallbackExtractor((in, params) -> {
            throw new ExtractException("OCR failed");
        });
        final ExtractData extractData =
                pdfExtractor.getText(new java.io.ByteArrayInputStream(createBlankPdfWithAttachment("attached text")), null);
        assertEquals("att", extractData.getContent());
        assertEquals("true", extractData.getValues("truncated")[0]);
    }

    @Test
    public void test_getText_fallback_blankPagesWithAttachment_tikaExtractor() throws Exception {
        final TikaExtractor tikaExtractor = new TikaExtractor();
        tikaExtractor.crawlerContainer = pdfExtractor.crawlerContainer;
        pdfExtractor.setFallbackExtractor(tikaExtractor);
        final ExtractData extractData =
                pdfExtractor.getText(new java.io.ByteArrayInputStream(createBlankPdfWithAttachment("attached text")), null);
        final String content = extractData.getContent();
        assertTrue(content.contains("attached text"));
        assertEquals(content.indexOf("attached text"), content.lastIndexOf("attached text"));
    }

    @Test
    public void test_getText_fallback_blankPagesWithAnnotationAttachment() throws Exception {
        pdfExtractor.setFallbackExtractor((in, params) -> new ExtractData("ocr text and attached text"));
        final ExtractData extractData =
                pdfExtractor.getText(new java.io.ByteArrayInputStream(createBlankPdfWithAnnotationAttachment("attached text")), null);
        assertEquals("ocr text and attached text", extractData.getContent());
    }

    private static byte[] createBlankPdfWithAnnotationAttachment(final String text) throws IOException {
        try (PDDocument document = new PDDocument(); java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
            final org.apache.pdfbox.pdmodel.PDPage page = new org.apache.pdfbox.pdmodel.PDPage();
            document.addPage(page);
            final org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationFileAttachment annotation =
                    new org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationFileAttachment();
            annotation.setFile(createFileSpecification(document, text));
            page.getAnnotations().add(annotation);
            document.save(out);
            return out.toByteArray();
        }
    }

    private static org.apache.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification createFileSpecification(
            final PDDocument document, final String text) throws IOException {
        final org.apache.pdfbox.pdmodel.common.filespecification.PDEmbeddedFile embeddedFile =
                new org.apache.pdfbox.pdmodel.common.filespecification.PDEmbeddedFile(document,
                        new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
        final org.apache.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification spec =
                new org.apache.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification();
        spec.setFile("note.txt");
        spec.setEmbeddedFile(embeddedFile);
        return spec;
    }

    private static byte[] createBlankPdfWithAttachment(final String text) throws IOException {
        try (PDDocument document = new PDDocument(); java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
            document.addPage(new org.apache.pdfbox.pdmodel.PDPage());
            final org.apache.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification spec =
                    createFileSpecification(document, text);
            final org.apache.pdfbox.pdmodel.PDEmbeddedFilesNameTreeNode tree = new org.apache.pdfbox.pdmodel.PDEmbeddedFilesNameTreeNode();
            tree.setNames(Map.of("note.txt", spec));
            final org.apache.pdfbox.pdmodel.PDDocumentNameDictionary names =
                    new org.apache.pdfbox.pdmodel.PDDocumentNameDictionary(document.getDocumentCatalog());
            names.setEmbeddedFiles(tree);
            document.getDocumentCatalog().setNames(names);
            document.save(out);
            return out.toByteArray();
        }
    }

    private static byte[] createBlankPdf() throws IOException {
        try (PDDocument document = new PDDocument(); java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
            document.addPage(new org.apache.pdfbox.pdmodel.PDPage());
            document.getDocumentInformation().setTitle("blank");
            document.save(out);
            return out.toByteArray();
        }
    }
}
