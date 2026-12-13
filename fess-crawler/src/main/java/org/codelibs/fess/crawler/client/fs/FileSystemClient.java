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
package org.codelibs.fess.crawler.client.fs;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.FileOwnerAttributeView;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.UserPrincipal;
import java.util.Date;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.codelibs.core.io.CloseableUtil;
import org.codelibs.core.io.InputStreamUtil;
import org.codelibs.core.lang.StringUtil;
import org.codelibs.core.timer.TimeoutManager;
import org.codelibs.core.timer.TimeoutTask;
import org.codelibs.fess.crawler.Constants;
import org.codelibs.fess.crawler.builder.RequestDataBuilder;
import org.codelibs.fess.crawler.client.AbstractCrawlerClient;
import org.codelibs.fess.crawler.client.AccessTimeoutTarget;
import org.codelibs.fess.crawler.entity.RequestData;
import org.codelibs.fess.crawler.entity.ResponseData;
import org.codelibs.fess.crawler.exception.ChildUrlsException;
import org.codelibs.fess.crawler.exception.CrawlerSystemException;
import org.codelibs.fess.crawler.exception.CrawlingAccessException;
import org.codelibs.fess.crawler.exception.MaxLengthExceededException;
import org.codelibs.fess.crawler.helper.ContentLengthHelper;
import org.codelibs.fess.crawler.helper.MimeTypeHelper;
import org.codelibs.fess.crawler.util.UserInfoUtil;

import jakarta.annotation.Resource;

/**
 * FileSystemClient is CrawlerClient implementation to crawl files on a file
 * system.
 *
 * @author shinsuke
 *
 */
public class FileSystemClient extends AbstractCrawlerClient {

    /** Logger instance for this class */
    private static final Logger logger = LogManager.getLogger(FileSystemClient.class);

    /** Key for file attribute view in metadata */
    public static final String FILE_ATTRIBUTE_VIEW = "fileAttributeView";

    /** Key for file user in metadata */
    public static final String FS_FILE_USER = "fsFileUser";

    /** Key for file groups in metadata */
    public static final String FS_FILE_GROUPS = "fsFileGroups";

    /** Init parameter deciding whether a symbolic link is followed. */
    public static final String FOLLOW_SYMLINK_PROPERTY = "followSymlink";

    /** Upper-case hex digits for percent-encoding */
    private static final HexFormat HEX_FORMAT = HexFormat.of().withUpperCase();

    /** Character encoding for files */
    protected String charset = Constants.UTF_8;

    /** Helper for managing content length limits */
    @Resource
    protected ContentLengthHelper contentLengthHelper;

    /** Flag to track initialization status */
    protected AtomicBoolean isInit = new AtomicBoolean(false);

    /**
     * Whether a symbolic link is followed. Following one indexes the file it points at a second
     * time, under the configuration that reached the link rather than the one that covers the
     * target, so the copy carries the roles of the link. Where a share is readable by more people
     * than the tree it links into, that is a way around the roles on the target.
     */
    protected boolean followSymlink = true;

    /**
     * Constructs a new FileSystemClient.
     */
    public FileSystemClient() {
        // Default constructor
    }

    /*
     * (non-Javadoc)
     *
     * @see org.codelibs.fess.crawler.client.CrawlerClient#doGet(java.lang.String)
     */
    @Override
    public ResponseData doGet(final String uri) {
        return processRequest(uri, true);
    }

    /**
     * Processes a request for the given URI.
     *
     * @param uri the URI to process
     * @param includeContent whether to include content in the response
     * @return the response data
     * @throws CrawlingAccessException if the request fails
     */
    protected ResponseData processRequest(final String uri, final boolean includeContent) {
        if (isInit.compareAndSet(false, true)) {
            init();
        }

        // start
        AccessTimeoutTarget accessTimeoutTarget = null;
        TimeoutTask accessTimeoutTask = null;
        if (accessTimeout != null) {
            accessTimeoutTarget = new AccessTimeoutTarget(Thread.currentThread());
            accessTimeoutTask = TimeoutManager.getInstance().addTimeoutTarget(accessTimeoutTarget, accessTimeout, false);
        }

        try {
            return getResponseData(uri, includeContent);
        } finally {
            if (accessTimeoutTarget != null) {
                accessTimeoutTarget.stop();
                if (accessTimeoutTask != null && !accessTimeoutTask.isCanceled()) {
                    accessTimeoutTask.cancel();
                }
            }
        }
    }

    /**
     * Gets response data for the given URI.
     *
     * @param uri the URI to get response data for
     * @param includeContent whether to include content in the response
     * @return the response data
     * @throws CrawlingAccessException if unable to access the URI
     * @throws ChildUrlsException if the URI represents a directory with child URLs
     */
    protected ResponseData getResponseData(final String uri, final boolean includeContent) {
        if (logger.isDebugEnabled()) {
            logger.debug("Accessing file system resource: uri={}, includeContent={}", UserInfoUtil.removeUserInfo(uri), includeContent);
        }
        final ResponseData responseData = new ResponseData();
        try {
            responseData.setMethod(Constants.GET_METHOD);
            final String filePath = preprocessUri(uri);
            responseData.setUrl(filePath);

            File file = null;
            try {
                file = new File(new URI(filePath));
            } catch (final URISyntaxException e) {
                logger.warn("Failed to parse file URI: uri={}, filePath={}", UserInfoUtil.removeUserInfo(uri),
                        UserInfoUtil.removeUserInfo(filePath), e);
            }

            if (file == null) {
                responseData.setHttpStatusCode(Constants.NOT_FOUND_STATUS_CODE);
                responseData.setCharSet(charset);
                responseData.setContentLength(0);
            } else if (isSkippedSymlink(file)) {
                logger.info("Skipped a symbolic link: file={}", file.getAbsolutePath());
                responseData.setHttpStatusCode(Constants.FORBIDDEN_STATUS_CODE);
                responseData.setCharSet(charset);
                responseData.setContentLength(0);
                responseData.setMimeType(APPLICATION_OCTET_STREAM);
            } else if (file.isFile()) {
                // check file size
                responseData.setContentLength(file.length());
                checkMaxContentLength(responseData);

                parseFileOwnerAttribute(responseData, file);

                responseData.setHttpStatusCode(Constants.OK_STATUS_CODE);
                responseData.setCharSet(getCharSet(file));
                responseData.setLastModified(new Date(file.lastModified()));
                if (file.canRead()) {
                    final MimeTypeHelper mimeTypeHelper = crawlerContainer.getComponent("mimeTypeHelper");
                    try (final InputStream is = new BufferedInputStream(new FileInputStream(file))) {
                        responseData.setMimeType(mimeTypeHelper.getContentType(is, file.getName()));
                    } catch (final Exception e) {
                        responseData.setMimeType(mimeTypeHelper.getContentType(null, file.getName()));
                    }

                    if (contentLengthHelper != null) {
                        final long maxLength = contentLengthHelper.getMaxLength(responseData.getMimeType());
                        if (responseData.getContentLength() > maxLength) {
                            throw new MaxLengthExceededException("The content length (" + responseData.getContentLength()
                                    + " byte) is over " + maxLength + " byte. The url is " + filePath);
                        }
                    }

                    if (includeContent) {
                        if (file.length() < maxCachedContentSize) {
                            try (InputStream contentStream = new BufferedInputStream(new FileInputStream(file))) {
                                responseData.setResponseBody(InputStreamUtil.getBytes(contentStream));
                            } catch (final Exception e) {
                                logger.warn("Failed to read file content: file={}, size={}", file.getAbsolutePath(), file.length(), e);
                                responseData.setHttpStatusCode(Constants.SERVER_ERROR_STATUS_CODE);
                            }
                        } else {
                            responseData.setResponseBody(file, false);
                            if (logger.isDebugEnabled()) {
                                logger.debug("File size exceeds cache threshold, using file reference: file={}, size={}, threshold={}",
                                        file.getAbsolutePath(), file.length(), maxCachedContentSize);
                            }
                        }
                    }
                } else {
                    // Forbidden
                    logger.warn("Access denied to file: file={}", file.getAbsolutePath());
                    responseData.setHttpStatusCode(Constants.FORBIDDEN_STATUS_CODE);
                    responseData.setMimeType(APPLICATION_OCTET_STREAM);
                }
            } else if (file.isDirectory()) {
                if (logger.isDebugEnabled()) {
                    logger.debug("Processing directory: directory={}", file.getAbsolutePath());
                }
                final Set<RequestData> requestDataSet = new HashSet<>();
                if (includeContent) {
                    final File[] files = file.listFiles();
                    if (files != null) {
                        if (logger.isDebugEnabled()) {
                            logger.debug("Found {} child entries in directory: directory={}", files.length, file.getAbsolutePath());
                        }
                        for (final File f : files) {
                            if (isSkippedSymlink(f)) {
                                logger.info("Skipped a symbolic link: file={}", f.getAbsolutePath());
                                continue;
                            }
                            if (isSymlinkLoop(file, f)) {
                                logger.info("Skipped a symbolic link that leads back to a parent directory: file={}", f.getAbsolutePath());
                                continue;
                            }
                            final String childUri = toFileUrl(f);
                            requestDataSet.add(RequestDataBuilder.newRequestData().get().url(childUri).build());
                        }
                    } else {
                        logger.warn("Unable to list directory contents: directory={}", file.getAbsolutePath());
                    }
                }
                throw new ChildUrlsException(requestDataSet, this.getClass().getName() + "#getResponseData");
            } else {
                logger.warn("File not found or is special file: path={}",
                        file != null ? file.getAbsolutePath() : UserInfoUtil.removeUserInfo(uri));
                responseData.setHttpStatusCode(Constants.NOT_FOUND_STATUS_CODE);
                responseData.setCharSet(charset);
                responseData.setContentLength(0);
            }
        } catch (final CrawlerSystemException e) {
            CloseableUtil.closeQuietly(responseData);
            throw e;
        } catch (final Exception e) {
            CloseableUtil.closeQuietly(responseData);
            throw new CrawlingAccessException("Could not access " + UserInfoUtil.removeUserInfo(uri), e);
        }

        return responseData;
    }

    /**
     * Builds the URL of a file, with non-ASCII characters percent-encoded as UTF-8.
     *
     * <p>{@link URI#toASCIIString()} applies Unicode NFC normalization. Its result is returned only
     * where it opens the same file, so that such a URL does not change. Otherwise, as on a file
     * system that keeps names as they are, the name is encoded without normalization.</p>
     *
     * @param file the file
     * @return the file URL
     */
    protected String toFileUrl(final File file) {
        final byte[] bytes = file.toURI().toString().getBytes(StandardCharsets.UTF_8);
        final StringBuilder buf = new StringBuilder(bytes.length);
        for (final byte b : bytes) {
            if (b >= 0) {
                buf.append((char) b);
            } else {
                buf.append('%').append(HEX_FORMAT.toHexDigits(b));
            }
        }
        final String exactUrl = buf.toString();
        try {
            // keep the NFC url where the file system opens the same file under it
            final String nfcUrl = file.toURI().toASCIIString();
            if (!nfcUrl.equals(exactUrl) && Files.isSameFile(new File(new URI(nfcUrl)).toPath(), file.toPath())) {
                return nfcUrl;
            }
        } catch (final IOException | URISyntaxException | RuntimeException e) {
            logger.debug("Not found under the NFC name: file={}", file.getAbsolutePath(), e);
        }
        return exactUrl;
    }

    /**
     * Parses file ownership attributes and adds them to the response data.
     *
     * @param responseData the response data to add attributes to
     * @param file the file to parse attributes from
     * @return the file owner attribute view
     * @throws CrawlingAccessException if parsing fails
     */
    protected FileOwnerAttributeView parseFileOwnerAttribute(final ResponseData responseData, final File file) {
        try {
            final FileOwnerAttributeView ownerAttrView = Files.getFileAttributeView(file.toPath(), FileOwnerAttributeView.class);
            if (ownerAttrView != null) {
                final UserPrincipal owner = ownerAttrView.getOwner();
                if (owner != null) {
                    responseData.addMetaData(FS_FILE_USER, owner.getName());
                }
            }

            final AclFileAttributeView aclFileAttributeView = Files.getFileAttributeView(file.toPath(), AclFileAttributeView.class);
            if (aclFileAttributeView != null) {
                responseData.addMetaData(FILE_ATTRIBUTE_VIEW, aclFileAttributeView);
                responseData.addMetaData(FS_FILE_GROUPS,
                        aclFileAttributeView.getAcl().stream().map(acl -> acl.principal().getName()).toArray(n -> new String[n]));
                return aclFileAttributeView;
            }
            final PosixFileAttributeView posixFileAttributeView = Files.getFileAttributeView(file.toPath(), PosixFileAttributeView.class);
            if (posixFileAttributeView != null) {
                responseData.addMetaData(FILE_ATTRIBUTE_VIEW, posixFileAttributeView);
                responseData.addMetaData(FS_FILE_GROUPS, new String[] { posixFileAttributeView.readAttributes().group().getName() });
                return posixFileAttributeView;
            }
            return ownerAttrView;
        } catch (final Exception e) {
            throw new CrawlingAccessException("Failed to parse file ownership attributes: file=" + file.getAbsolutePath(), e);
        }
    }

    @Override
    public void init() {
        super.init();
        followSymlink = getInitParameter(FOLLOW_SYMLINK_PROPERTY, Boolean.valueOf(followSymlink), Boolean.class).booleanValue();
        if (logger.isDebugEnabled()) {
            logger.debug("followSymlink={}", followSymlink);
        }
    }

    /**
     * Determines whether the given file must be left alone because it is a symbolic link and
     * links are not being followed.
     *
     * @param file the file to check
     * @return true if the file is to be skipped
     */
    protected boolean isSkippedSymlink(final File file) {
        return !followSymlink && Files.isSymbolicLink(file.toPath());
    }

    /**
     * Determines whether a child of a directory is a link to a directory that the listing already
     * went through, which would be listed again under a longer url without end. That is a link whose
     * target is the directory itself, one of its parents on disk, or a directory on the path of its
     * url. A link that is broken or points elsewhere is not a loop.
     *
     * @param dir the directory being listed
     * @param child a child of the directory
     * @return true if following the child would loop
     */
    protected boolean isSymlinkLoop(final File dir, final File child) {
        if (!Files.isSymbolicLink(child.toPath()) || !child.isDirectory()) {
            return false;
        }
        try {
            final Path target = child.toPath().toRealPath();
            if (dir.toPath().toRealPath().startsWith(target)) {
                return true;
            }
            for (File parent = dir; parent != null; parent = parent.getParentFile()) {
                if (parent.toPath().toRealPath().equals(target)) {
                    return true;
                }
            }
        } catch (final IOException e) {
            logger.debug("Failed to resolve a symbolic link: file={}", child.getAbsolutePath(), e);
        }
        return false;
    }

    /**
     * Returns whether a symbolic link is followed.
     *
     * @return true if symbolic links are followed
     */
    public boolean isFollowSymlink() {
        return followSymlink;
    }

    /**
     * Sets whether a symbolic link is followed.
     *
     * @param followSymlink true to follow symbolic links
     */
    public void setFollowSymlink(final boolean followSymlink) {
        this.followSymlink = followSymlink;
    }

    /**
     * Preprocesses a URI to ensure it's in the correct format for file system access.
     *
     * @param uri the URI to preprocess
     * @return the preprocessed URI
     * @throws CrawlerSystemException if the URI is empty
     */
    protected String preprocessUri(final String uri) {
        if (StringUtil.isEmpty(uri)) {
            throw new CrawlerSystemException("File system URI is empty. Please provide a valid file path or file:// URI.");
        }

        String filePath = uri;
        if (!filePath.startsWith("file:")) {
            filePath = "file://" + filePath;
        }

        final StringBuilder buf = new StringBuilder(filePath.length() + 100);
        try {
            // by code point: each half of a surrogate pair cannot be encoded on its own
            for (int i = 0; i < filePath.length(); i += Character.charCount(filePath.codePointAt(i))) {
                final int c = filePath.codePointAt(i);
                if (c == ' ') {
                    buf.append("%20");
                } else {
                    final String str = Character.toString(c);
                    if (StringUtil.isAsciiPrintable(str)) {
                        buf.append(str);
                    } else {
                        buf.append(URLEncoder.encode(str, charset));
                    }
                }
            }
        } catch (final UnsupportedEncodingException e) {
            return filePath;
        }
        return buf.toString();
    }

    /**
     * Gets the character set for the given file.
     *
     * @param file the file to get the character set for
     * @return the character set
     */
    protected String getCharSet(final File file) {
        return charset;
    }

    /**
     * Gets the character encoding used for files.
     *
     * @return the character encoding
     */
    public String getCharset() {
        return charset;
    }

    /**
     * Sets the character encoding used for files.
     *
     * @param charset the character encoding to set
     */
    public void setCharset(final String charset) {
        this.charset = charset;
    }

    /**
     * Executes a HEAD request for the given URL.
     * @param url The URL to request.
     * @return The ResponseData.
     */
    @Override
    public ResponseData doHead(final String url) {
        try {
            final ResponseData responseData = processRequest(url, false);
            responseData.setMethod(Constants.HEAD_METHOD);
            return responseData;
        } catch (final ChildUrlsException e) {
            return null;
        }
    }

}
