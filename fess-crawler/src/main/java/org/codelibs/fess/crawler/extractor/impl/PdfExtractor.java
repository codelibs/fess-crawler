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

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Writer;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSInputStream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDDocumentNameDictionary;
import org.apache.pdfbox.pdmodel.PDEmbeddedFilesNameTreeNode;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDNameTreeNode;
import org.apache.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification;
import org.apache.pdfbox.pdmodel.common.filespecification.PDEmbeddedFile;
import org.apache.pdfbox.pdmodel.common.filespecification.PDFileSpecification;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotation;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationFileAttachment;
import org.apache.pdfbox.text.PDFTextStripper;
import org.codelibs.core.exception.IORuntimeException;
import org.codelibs.core.io.FileUtil;
import org.codelibs.core.lang.StringUtil;
import org.codelibs.fess.crawler.entity.ExtractData;
import org.codelibs.fess.crawler.exception.CrawlerSystemException;
import org.codelibs.fess.crawler.exception.ExtractException;
import org.codelibs.fess.crawler.exception.MaxLengthExceededException;
import org.codelibs.fess.crawler.extractor.Extractor;
import org.codelibs.fess.crawler.extractor.ExtractorFactory;
import org.codelibs.fess.crawler.helper.MimeTypeHelper;
import org.codelibs.fess.crawler.util.UserInfoUtil;

/**
 * PdfExtractor extracts text content from PDF files using Apache PDFBox.
 * It supports password-protected PDFs and can extract embedded documents and annotations.
 *
 * <p>Text extraction is run on a background worker via an {@link ExecutorService} with a
 * configurable timeout. When a timeout occurs, the worker is cancelled (interrupted) and
 * a short grace period is honoured before the underlying {@link PDDocument} is closed,
 * which reduces (does not eliminate) the {@code COSStream is closed} race that can
 * otherwise surface as a secondary failure when PDFBox does not honour the interrupt
 * promptly. PDFBox does not consistently honour {@link Thread#interrupt()} for native
 * I/O, so in worst-case scenarios the worker may still be inside a PDFBox call when the
 * grace period elapses and the document is closed.
 *
 * <p>Features:
 * <ul>
 *   <li>Text extraction from PDF pages</li>
 *   <li>Embedded document extraction</li>
 *   <li>Annotation extraction (file attachments)</li>
 *   <li>Metadata extraction</li>
 *   <li>Password-protected PDF support</li>
 *   <li>Configurable timeout for extraction process</li>
 *   <li>Configurable grace period for orderly cancellation before document close</li>
 * </ul>
 *
 * <p>The supplied input stream is first spooled to a temporary file and the PDF is
 * loaded from that file (rather than buffering the whole document into a
 * {@code byte[]} in memory), which reduces peak heap usage for large PDFs; the
 * temp file is deleted once extraction completes. The number of bytes spooled is
 * bounded by {@link #maxContentLength} (opt-in; default unlimited): oversized
 * input is rejected with {@link MaxLengthExceededException} before the temp file
 * can grow without bound, so a hostile stream cannot fill the temp filesystem.
 * The extracted text is bounded
 * by {@link #maxTextLength} (default unlimited), mirroring the truncate-not-reject
 * convention used by {@link TextExtractor} and {@link MarkdownExtractor}: once the
 * cap is reached, further writes to the output are silently dropped and the
 * returned {@link ExtractData} carries {@code truncated=true} and
 * {@code maxTextLength=<value>} metadata entries.</p>
 *
 * @author shinsuke
 */
public class PdfExtractor extends PasswordBasedExtractor {
    /** Logger instance for this class. */
    private static final Logger logger = LogManager.getLogger(PdfExtractor.class);

    /** Counter used to give worker threads unique, descriptive names. */
    private static final AtomicLong WORKER_COUNTER = new AtomicLong();

    /**
     * Daemon thread factory used by per-call executors. Daemon threads do not block JVM
     * shutdown, so a runaway PDFBox worker cannot prevent the host process from exiting.
     */
    private static final ThreadFactory DAEMON_THREAD_FACTORY = r -> {
        final Thread t = new Thread(r, "PdfExtractor-worker-" + WORKER_COUNTER.incrementAndGet());
        t.setDaemon(true);
        return t;
    };

    /** Timeout for PDF extraction in milliseconds (default: 30 seconds). */
    protected long timeout = 30000L; // 30sec

    /**
     * Retained for source compatibility with subclasses that referenced this field
     * directly. The current {@link ExecutorService}-based implementation always uses
     * daemon worker threads (see {@link #DAEMON_THREAD_FACTORY}) and this field is no
     * longer consulted by {@link #getText(InputStream, Map)}.
     *
     * @deprecated No longer used; daemon worker threads are always used regardless of
     *             this value. Kept only so existing subclasses still compile.
     */
    @Deprecated
    protected boolean isDaemonThread = true;

    /**
     * Grace period (in milliseconds) to wait after cancellation for the worker thread to
     * stop before the underlying {@link PDDocument} is closed. Default: 2 seconds.
     */
    protected long cancelGracePeriodMs = 2000L;

    /**
     * Maximum number of characters to accumulate in the extracted text output
     * (page text plus embedded-document and annotation text). The default is
     * {@link Long#MAX_VALUE}, which is effectively unlimited. Values less than
     * or equal to zero explicitly disable the limit.
     *
     * <p>The limit is measured in Java {@code char} units (UTF-16 code units).
     * At the truncation boundary, an unpaired high surrogate is dropped to avoid
     * leaving an invalid string.
     */
    protected long maxTextLength = Long.MAX_VALUE;

    /**
     * Maximum number of input bytes spooled to the temporary file before
     * rejecting oversized PDFs with {@link MaxLengthExceededException}. Values
     * less than or equal to zero (the default) disable the limit, preserving the
     * previous unbounded spool. Bounds temp-file (disk) usage for hostile or
     * huge streams.
     */
    protected long maxContentLength = 0;

    /**
     * Extractor used when PDFBox extracts no text from the pages of a PDF, such as a scanned PDF,
     * even if its attached files have text. Its result, unless blank, replaces the extracted text,
     * so it has to extract the attached files too. For example, a {@link TikaExtractor} with Tesseract OCR enabled. If null, no fallback is performed.
     */
    protected Extractor fallbackExtractor;

    /**
     * Creates a new PdfExtractor instance.
     */
    public PdfExtractor() {
        super();
    }

    /*
     * (non-Javadoc)
     *
     * @see org.codelibs.fess.crawler.extractor.Extractor#getText(java.io.InputStream,
     * java.util.Map)
     */
    @Override
    public ExtractData getText(final InputStream in, final Map<String, String> params) {
        if (in == null) {
            throw new CrawlerSystemException("PDF input stream is null. Cannot extract text from null input.");
        }

        final String password = getPassword(params);
        File tempFile = null;
        try {
            // Spool the input to a temp file and load PDFBox from the file rather than
            // buffering the whole document into memory (the previous RandomAccessReadBuffer
            // approach). This reduces peak heap for large PDFs; see createTempFile
            // usage in JodExtractor for the same spool-to-disk convention used elsewhere in
            // this module. The temp file is removed in the outer finally block below, after
            // the PDDocument (and its file handle) has been closed.
            tempFile = createTempFile("pdfExtractor-", ".pdf", null);
            try (OutputStream out = Files.newOutputStream(tempFile.toPath())) {
                limitInputStream(in, maxContentLength).transferTo(out);
            } catch (final IOException e) {
                throw new IORuntimeException(e);
            }

            try (PDDocument document = Loader.loadPDF(tempFile, password)) {
                final BoundedTextWriter writer = new BoundedTextWriter(maxTextLength);
                final PDFTextStripper stripper = createStripper();
                final AtomicBoolean pageTextBlank = new AtomicBoolean();

                final ExecutorService executor = Executors.newSingleThreadExecutor(DAEMON_THREAD_FACTORY);
                try {
                    final Future<?> future = executor.submit(() -> {
                        try {
                            stripper.writeText(document, writer);
                            // Checked before the attached files are appended: their text is not the text of the pages.
                            pageTextBlank.set(fallbackExtractor != null && StringUtil.isBlank(writer.getContent()));
                            extractEmbeddedDocuments(document, writer);
                            extractAnnotations(document, writer);
                        } catch (final IOException e) {
                            throw new CrawlerSystemException("Failed to extract PDF text.", e);
                        }
                    });
                    try {
                        future.get(timeout, TimeUnit.MILLISECONDS);
                    } catch (final TimeoutException e) {
                        future.cancel(true);
                        throw new ExtractException("PDFBox process cannot finish in " + timeout + " ms.", e);
                    } catch (final ExecutionException e) {
                        final Throwable cause = e.getCause() != null ? e.getCause() : e;
                        if (cause instanceof ExtractException) {
                            throw (ExtractException) cause;
                        }
                        throw new ExtractException("PDF extraction failed.", cause);
                    } catch (final InterruptedException e) {
                        future.cancel(true);
                        Thread.currentThread().interrupt();
                        throw new ExtractException("PDF extraction was interrupted.", e);
                    }
                } finally {
                    // Stop any laggard task and wait briefly so the worker stops touching the
                    // PDDocument before try-with-resources closes it. This reduces (does not
                    // eliminate) the "COSStream is closed" secondary failure on cancellation:
                    // PDFBox does not consistently honour Thread.interrupt for native I/O, so
                    // the race remains in worst-case scenarios.
                    executor.shutdownNow();
                    try {
                        if (!executor.awaitTermination(cancelGracePeriodMs, TimeUnit.MILLISECONDS) && logger.isDebugEnabled()) {
                            logger.debug("PdfExtractor worker did not terminate within {} ms grace period.", cancelGracePeriodMs);
                        }
                    } catch (final InterruptedException ignore) {
                        Thread.currentThread().interrupt();
                    }
                }

                String content = writer.getContent();
                boolean truncated = writer.isTruncated();
                if (pageTextBlank.get()) {
                    final String fallbackContent = extractTextByFallback(tempFile, params, content);
                    // A blank or unchanged result keeps the text of the attached files.
                    if (StringUtil.isNotBlank(fallbackContent) && !fallbackContent.equals(content)) {
                        final BoundedTextWriter fallbackWriter = new BoundedTextWriter(maxTextLength);
                        fallbackWriter.write(fallbackContent);
                        content = fallbackWriter.getContent();
                        truncated = fallbackWriter.isTruncated();
                    }
                }
                final ExtractData extractData = new ExtractData(content);
                if (truncated) {
                    if (logger.isWarnEnabled()) {
                        logger.warn("Extracted PDF content truncated: maxTextLength={}", maxTextLength);
                    }
                    extractData.putValue("truncated", "true");
                    extractData.putValue("maxTextLength", Long.toString(maxTextLength));
                }
                extractMetadata(document, extractData);
                return extractData;
            }
        } catch (final ExtractException e) {
            throw e;
        } catch (final CrawlerSystemException e) {
            throw e;
        } catch (final InvalidPasswordException e) {
            // Name the reason in the message, which is the first line of the error log of the failure URL:
            // without it, an encrypted PDF cannot be told from a broken one.
            if (password == null) {
                throw new ExtractException("Failed to load PDF: the PDF is encrypted and no password is configured for it.", e);
            }
            throw new ExtractException("Failed to load PDF: the PDF is encrypted and the configured password is incorrect.", e);
        } catch (final IOException e) {
            throw new ExtractException("Failed to load PDF.", e);
        } catch (final Exception e) {
            throw new ExtractException(e);
        } finally {
            if (tempFile != null) {
                FileUtil.deleteInBackground(tempFile);
            }
        }
    }

    /**
     * Extracts the text of a PDF with {@link #fallbackExtractor}.
     * If the extraction fails, the given content is returned.
     *
     * @param file the spooled PDF file
     * @param params the extraction parameters
     * @param content the content extracted by PDFBox
     * @return the extracted text
     */
    protected String extractTextByFallback(final File file, final Map<String, String> params, final String content) {
        if (logger.isDebugEnabled()) {
            logger.debug("No text is extracted from the PDF pages. Retrying with {}.", fallbackExtractor.getClass().getSimpleName());
        }
        try (InputStream in = new FileInputStream(file)) {
            final ExtractData extractData = fallbackExtractor.getText(in, params);
            if (extractData != null && extractData.getContent() != null) {
                return extractData.getContent();
            }
        } catch (final Exception e) {
            logger.warn("Failed to extract PDF text with the fallback extractor: url={}",
                    params != null ? UserInfoUtil.removeUserInfo(params.get(ExtractData.URL)) : null, e);
        }
        return content;
    }

    /**
     * Creates a {@link PDFTextStripper} for the extraction. Subclasses may override this
     * factory method to inject a custom stripper (for example, to simulate slow extraction
     * in tests).
     *
     * @return a newly created text stripper
     * @throws IOException if the stripper cannot be constructed
     */
    protected PDFTextStripper createStripper() throws IOException {
        return new PDFTextStripper();
    }

    /**
     * A {@link Writer} that accumulates into an internal buffer capped at
     * {@code maxLength} characters. Writes beyond the cap are silently
     * discarded (matching the truncate-not-reject {@code maxTextLength}
     * convention used elsewhere in this module, see
     * {@link AbstractExtractor#readWithLimit(java.io.Reader, long)}), so
     * {@link PDFTextStripper#writeText(PDDocument, Writer)} and the
     * embedded-document/annotation appenders below never accumulate more than
     * {@code maxLength} characters regardless of how large the source PDF is.
     * At the truncation boundary a trailing unpaired high surrogate is dropped
     * so the buffered content is always a valid UTF-16 sequence.
     */
    protected static final class BoundedTextWriter extends Writer {
        /** The accumulated text. */
        private final StringBuilder sb = new StringBuilder();

        /** The maximum number of characters to accumulate; {@code <= 0} means unlimited. */
        private final long maxLength;

        /** Whether truncation has occurred. */
        private boolean truncated;

        /**
         * Creates a new bounded writer.
         * @param maxLength the maximum number of characters to accumulate
         */
        BoundedTextWriter(final long maxLength) {
            this.maxLength = maxLength;
        }

        @Override
        public void write(final char[] cbuf, final int off, final int len) {
            if (truncated || len <= 0) {
                return;
            }
            if (maxLength > 0 && (long) sb.length() + len > maxLength) {
                final int remaining = (int) (maxLength - sb.length());
                if (remaining > 0) {
                    sb.append(cbuf, off, remaining);
                }
                if (sb.length() > 0 && Character.isHighSurrogate(sb.charAt(sb.length() - 1))) {
                    sb.setLength(sb.length() - 1);
                }
                truncated = true;
                return;
            }
            sb.append(cbuf, off, len);
        }

        @Override
        public void flush() {
            // no-op: content is accumulated directly in the internal StringBuilder
        }

        @Override
        public void close() {
            // no-op: no underlying resource to release
        }

        /**
         * Returns whether truncation has occurred.
         * @return {@code true} if the cap was reached
         */
        boolean isTruncated() {
            return truncated;
        }

        /**
         * Returns the accumulated (possibly truncated) content.
         * @return the accumulated content
         */
        String getContent() {
            return sb.toString();
        }
    }

    /**
     * Extracts text from file attachments in PDF annotations.
     * @param doc the PDF document
     * @param writer the writer to append extracted text to
     */
    protected void extractAnnotations(final PDDocument doc, final Writer writer) {
        for (final PDPage page : doc.getPages()) {
            try {
                for (final PDAnnotation annotation : page.getAnnotations()) {
                    if (annotation instanceof final PDAnnotationFileAttachment annotationFileAttachment) {
                        final PDFileSpecification fileSpec = annotationFileAttachment.getFile();
                        if (fileSpec instanceof final PDComplexFileSpecification complexFileSpec) {
                            final PDEmbeddedFile embeddedFile = getEmbeddedFile(complexFileSpec);
                            extractFile(complexFileSpec.getFilename(), embeddedFile, writer);
                        }
                    }
                }
            } catch (final IOException e) {
                logger.warn("Failed to parse annotation.", e);
            }
        }
    }

    /**
     * Extracts text from an embedded file using the appropriate extractor.
     * @param filename the filename of the embedded file
     * @param embeddedFile the embedded file to extract text from
     * @param writer the writer to append extracted text to
     */
    protected void extractFile(final String filename, final PDEmbeddedFile embeddedFile, final Writer writer) {
        final MimeTypeHelper mimeTypeHelper = getMimeTypeHelper();
        final ExtractorFactory extractorFactory = getExtractorFactory();
        final String mimeType = mimeTypeHelper.getContentType(null, filename);
        if (mimeType != null) {
            final Extractor extractor = extractorFactory.getExtractor(mimeType);
            if (extractor != null) {
                try (COSInputStream is = embeddedFile.createInputStream()) {
                    final Map<String, String> map = new HashMap<>();
                    map.put(ExtractData.RESOURCE_NAME_KEY, filename);
                    final String content = extractor.getText(is, map).getContent();
                    writer.write(content);
                    writer.write('\n');
                } catch (final Exception e) {
                    if (logger.isDebugEnabled()) {
                        logger.debug("Exception in an internal extractor.", e);
                    }
                }
            }
        }
    }

    /**
     * Extracts text from embedded documents in the PDF.
     * @param document the PDF document
     * @param writer the writer to append extracted text to
     */
    protected void extractEmbeddedDocuments(final PDDocument document, final Writer writer) {
        final PDDocumentNameDictionary namesDictionary = new PDDocumentNameDictionary(document.getDocumentCatalog());
        final PDEmbeddedFilesNameTreeNode efTree = namesDictionary.getEmbeddedFiles();
        if (efTree == null) {
            return;
        }

        try {
            final Map<String, PDComplexFileSpecification> embeddedFileNames = efTree.getNames();
            if (embeddedFileNames != null) {
                processEmbeddedDocNames(embeddedFileNames, writer);
            } else {
                final List<PDNameTreeNode<PDComplexFileSpecification>> kids = efTree.getKids();
                if (kids == null) {
                    return;
                }
                for (final PDNameTreeNode<PDComplexFileSpecification> node : kids) {
                    processEmbeddedDocNames(node.getNames(), writer);
                }
            }
        } catch (final IOException e) {
            logger.warn("Failed to parse embedded documents.", e);
        }
    }

    /**
     * Processes embedded document names and extracts text from them.
     * @param embeddedFileNames the map of embedded file names to specifications
     * @param writer the writer to append extracted text to
     */
    protected void processEmbeddedDocNames(final Map<String, PDComplexFileSpecification> embeddedFileNames, final Writer writer) {
        if (embeddedFileNames == null || embeddedFileNames.isEmpty()) {
            return;
        }

        for (final Map.Entry<String, PDComplexFileSpecification> ent : embeddedFileNames.entrySet()) {
            final PDComplexFileSpecification spec = ent.getValue();
            if (spec != null) {
                final PDEmbeddedFile embeddedFile = getEmbeddedFile(spec);
                extractFile(ent.getKey(), embeddedFile, writer);
            }
        }
    }

    /**
     * Gets the embedded file from a file specification, trying different platform-specific variants.
     * @param fileSpec the file specification
     * @return the embedded file, or null if not found
     */
    protected PDEmbeddedFile getEmbeddedFile(final PDComplexFileSpecification fileSpec) {
        // search for the first available alternative of the embedded file
        PDEmbeddedFile embeddedFile = null;
        if (fileSpec != null) {
            embeddedFile = fileSpec.getEmbeddedFileUnicode();
            if (embeddedFile == null) {
                embeddedFile = fileSpec.getEmbeddedFileDos();
            }
            if (embeddedFile == null) {
                embeddedFile = fileSpec.getEmbeddedFileMac();
            }
            if (embeddedFile == null) {
                embeddedFile = fileSpec.getEmbeddedFileUnix();
            }
            if (embeddedFile == null) {
                embeddedFile = fileSpec.getEmbeddedFile();
            }
        }
        return embeddedFile;
    }

    /**
     * Extracts metadata from the PDF document and adds it to the extraction result.
     * @param document the PDF document
     * @param extractData the extraction data to add metadata to
     */
    protected void extractMetadata(final PDDocument document, final ExtractData extractData) {
        final PDDocumentInformation info = document.getDocumentInformation();
        if (info == null) {
            return;
        }

        for (final String key : info.getMetadataKeys()) {
            final String value = info.getCustomMetadataValue(key);
            addMetadata(extractData, key, value);
        }
    }

    /**
     * Adds metadata to the extraction data if the value is not null.
     * @param extractData the extraction data
     * @param name the metadata name
     * @param value the metadata value
     */
    protected void addMetadata(final ExtractData extractData, final String name, final String value) {
        if (value != null) {
            extractData.putValue(name, value);
        }
    }

    /**
     * Gets the timeout for PDF extraction in milliseconds.
     * @return the timeout in milliseconds
     */
    public long getTimeout() {
        return timeout;
    }

    /**
     * Sets the timeout for PDF extraction in milliseconds.
     * @param timeout the timeout in milliseconds
     */
    public void setTimeout(final long timeout) {
        this.timeout = timeout;
    }

    /**
     * Gets the grace period (in milliseconds) used after cancellation, before the
     * underlying {@link PDDocument} is closed.
     * @return the grace period in milliseconds
     */
    public long getCancelGracePeriodMs() {
        return cancelGracePeriodMs;
    }

    /**
     * Sets the grace period (in milliseconds) used after cancellation, before the
     * underlying {@link PDDocument} is closed. The default is 2000 ms.
     * @param cancelGracePeriodMs the grace period in milliseconds; must be non-negative
     * @throws IllegalArgumentException if {@code cancelGracePeriodMs} is negative
     */
    public void setCancelGracePeriodMs(final long cancelGracePeriodMs) {
        if (cancelGracePeriodMs < 0L) {
            throw new IllegalArgumentException("cancelGracePeriodMs must be non-negative: " + cancelGracePeriodMs);
        }
        this.cancelGracePeriodMs = cancelGracePeriodMs;
    }

    /**
     * Sets whether the extraction thread should be a daemon thread.
     *
     * <p>Retained for backwards compatibility. The {@link ExecutorService}-based
     * implementation always uses daemon worker threads, so this setter is effectively a
     * no-op.
     *
     * @param isDaemonThread ignored; daemon worker threads are always used
     * @deprecated Worker threads are always daemon threads now; this setter has no effect.
     */
    @Deprecated
    public void setDaemonThread(final boolean isDaemonThread) {
        // no-op: daemon worker threads are always used
    }

    /**
     * Returns the maximum number of characters that will be accumulated in the
     * extracted text output.
     *
     * @return the maximum text length
     */
    public long getMaxTextLength() {
        return maxTextLength;
    }

    /**
     * Sets the maximum number of characters that will be accumulated in the
     * extracted text output. The default is {@link Long#MAX_VALUE}, which is
     * effectively unlimited. Values less than or equal to zero explicitly
     * disable the limit.
     *
     * <p>The limit is measured in Java {@code char} units (UTF-16 code units).
     * At the truncation boundary, an unpaired high surrogate is dropped to avoid
     * leaving an invalid string.
     *
     * @param maxTextLength the maximum text length
     */
    public void setMaxTextLength(final long maxTextLength) {
        this.maxTextLength = maxTextLength;
    }

    /**
     * Returns the maximum number of input bytes that will be spooled to the
     * temporary file before oversized PDFs are rejected with
     * {@link MaxLengthExceededException}.
     *
     * @return the maximum input content length in bytes
     */
    public long getMaxContentLength() {
        return maxContentLength;
    }

    /**
     * Sets the maximum number of input bytes spooled to the temporary file before
     * oversized PDFs are rejected with {@link MaxLengthExceededException}. Values
     * less than or equal to zero (the default) disable the limit, preserving the
     * previous unbounded spool. Bounding the spooled size bounds temp-file (disk)
     * usage, so a hostile or accidentally huge stream cannot fill the temp
     * filesystem.
     *
     * @param maxContentLength the maximum input content length in bytes
     */
    public void setMaxContentLength(final long maxContentLength) {
        this.maxContentLength = maxContentLength;
    }

    /**
     * Sets the extractor used when PDFBox extracts no text from a PDF, such as a scanned PDF.
     *
     * @param fallbackExtractor the fallback extractor, or null to disable the fallback
     */
    public void setFallbackExtractor(final Extractor fallbackExtractor) {
        this.fallbackExtractor = fallbackExtractor;
    }
}
