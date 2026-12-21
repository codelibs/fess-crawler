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
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.codelibs.core.lang.StringUtil;
import org.codelibs.fess.crawler.Constants;
import org.codelibs.fess.crawler.container.CrawlerContainer;
import org.codelibs.fess.crawler.entity.RequestData;
import org.codelibs.fess.crawler.entity.ResponseData;
import org.codelibs.fess.crawler.entity.UrlQueue;
import org.codelibs.fess.crawler.exception.CrawlerSystemException;
import org.codelibs.fess.crawler.exception.MaxLengthExceededException;
import org.codelibs.fess.crawler.util.CrawlingParameterUtil;
import org.codelibs.fess.crawler.util.FileNameUtil;

import jakarta.annotation.Resource;

/**
 * Abstract base class for CrawlerClient implementations.
 * Provides common functionality for handling initialization parameters,
 * content length checks, and default method implementations.
 * It defines the basic structure and configuration options for crawler clients.
 */
public abstract class AbstractCrawlerClient implements CrawlerClient {

    private static final Logger logger = LogManager.getLogger(AbstractCrawlerClient.class);

    /** The MIME type for application/octet-stream. */
    protected static final String APPLICATION_OCTET_STREAM = "application/octet-stream";

    /** The property name for access timeout. */
    public static final String ACCESS_TIMEOUT_PROPERTY = "accessTimeout";

    /** The property name for maximum content length. */
    public static final String MAX_CONTENT_LENGTH = "maxContentLength";

    /**
     * The key of the initialization parameter that returns a resource over the content length limit without its
     * content, marked with {@link ResponseData#isOverMaxContentLength()}, instead of rejecting it.
     */
    public static final String SKIP_CONTENT_OVER_MAX_LENGTH = "skipContentOverMaxLength";

    /** Property name for the charset of the percent-encoded file name in a URL. */
    public static final String FILE_NAME_ENCODING = "fileNameEncoding";

    /** The property name for maximum cached content size. */
    public static final String MAX_CACHED_CONTENT_SIZE = "maxCachedContentSize";

    /** The crawler container. */
    @Resource
    protected CrawlerContainer crawlerContainer;

    /** The initialization parameter map. */
    protected Map<String, Object> initParamMap;

    /** The maximum cached content size in bytes. Default is 1MB. */
    protected long maxCachedContentSize = 1024L * 1024L; // 1MB

    /** The access timeout in seconds. Default is null (no timeout). */
    protected Integer accessTimeout = null; // seconds

    /** The maximum content length in bytes. Default is null (no limit). */
    protected Long maxContentLength = null;

    /** Whether a resource over the content length limit is returned without its content instead of being rejected. */
    protected boolean skipContentOverMaxLength = false;

    /** The charset of the percent-encoded file name in a URL. Default is null (see {@link #getFileNameFromUrl(String)}). */
    protected String fileNameEncoding = null;

    /**
     * Constructs a new AbstractCrawlerClient.
     */
    public AbstractCrawlerClient() {
        // NOP
    }

    /**
     * Initializes the client with parameters from initParamMap.
     * Sets maxContentLength, accessTimeout, and maxCachedContentSize.
     */
    public void init() {
        // max content length
        final Long maxContentLengthParam = getInitParameter(MAX_CONTENT_LENGTH, maxContentLength, Long.class);
        if (maxContentLengthParam != null) {
            maxContentLength = maxContentLengthParam;
        }

        // content over the max content length
        final Boolean skipContentParam = getInitParameter(SKIP_CONTENT_OVER_MAX_LENGTH, skipContentOverMaxLength, Boolean.class);
        if (skipContentParam != null) {
            skipContentOverMaxLength = skipContentParam;
        }

        // charset of the file name in a URL
        final String fileNameEncodingParam = getInitParameter(FILE_NAME_ENCODING, fileNameEncoding, String.class);
        if (StringUtil.isNotBlank(fileNameEncodingParam)) {
            fileNameEncoding = fileNameEncodingParam;
        }

        // access timeout
        final Integer accessTimeoutParam = getInitParameter(ACCESS_TIMEOUT_PROPERTY, accessTimeout, Integer.class);
        if (accessTimeoutParam != null) {
            accessTimeout = accessTimeoutParam;
        }

        // max cached content size
        final Long maxCachedContentSizeParam = getInitParameter(MAX_CACHED_CONTENT_SIZE, null, Long.class);
        if (maxCachedContentSizeParam != null) {
            maxCachedContentSize = maxCachedContentSizeParam;
        }
    }

    /**
     * Retrieves an initialization parameter, converting it to the specified class type.
     * @param <T> The type of the parameter.
     * @param key The key of the parameter.
     * @param defaultValue The default value if the parameter is not found.
     * @param clazz The class type to convert the parameter to.
     * @return The parameter value, or the default value if not found.
     */
    protected <T> T getInitParameter(final String key, final T defaultValue, final Class<T> clazz) {
        if (initParamMap != null) {
            try {
                final Object paramValue = initParamMap.get(key);
                if (paramValue == null) {
                    return defaultValue;
                }

                return convertObj(paramValue, clazz);
            } catch (final Exception e) {
                logger.warn("Could not load init parameters: " + key + " from " + initParamMap, e);
            }
        }
        return defaultValue;
    }

    /**
     * Converts an object to the specified class type.
     * @param <T> The target type.
     * @param value The object to convert.
     * @param clazz The class type to convert to.
     * @return The converted object.
     */
    @SuppressWarnings("unchecked")
    protected <T> T convertObj(final Object value, final Class<T> clazz) {
        if (clazz.isAssignableFrom(String.class)) {
            return (T) value.toString();
        }
        if (clazz.isAssignableFrom(Long.class)) {
            if (!(value instanceof Long)) {
                return (T) Long.valueOf(value.toString());
            }
        } else if (clazz.isAssignableFrom(Integer.class)) {
            if (!(value instanceof Integer)) {
                return (T) Integer.valueOf(value.toString());
            }
        } else if (clazz.isAssignableFrom(Double.class)) {
            if (!(value instanceof Double)) {
                return (T) Double.valueOf(value.toString());
            }
        } else if (clazz.isAssignableFrom(Float.class)) {
            if (!(value instanceof Float)) {
                return (T) Float.valueOf(value.toString());
            }
        } else if (clazz.isAssignableFrom(Boolean.class) && !(value instanceof Boolean)) {
            return (T) Boolean.valueOf(value.toString());
        }
        return (T) value;
    }

    /**
     * Sets the initialization parameter map.
     * @param params The map of parameters.
     */
    @Override
    public void setInitParameterMap(final Map<String, Object> params) {
        initParamMap = params;
    }

    /**
     * Executes the request based on the HTTP method.
     * @param request The request data.
     * @return The response data.
     */
    @Override
    public ResponseData execute(final RequestData request) {
        return switch (request.getMethod()) {
        case GET -> doGet(request);
        case HEAD -> doHead(request.getUrl());
        case POST -> doPost(request.getUrl());
        default -> throw new CrawlerSystemException(request.getMethod() + " method is not supported.");
        };
    }

    /**
     * Checks if the content length exceeds the maximum allowed length.
     * @param responseData The response data.
     */
    protected void checkMaxContentLength(final ResponseData responseData) {
        if (maxContentLength != null) {
            checkContentLength(responseData, maxContentLength.longValue(), responseData.getUrl());
        }
    }

    /**
     * Rejects a resource that is longer than the limit. With {@link #skipContentOverMaxLength} the resource is only
     * marked, and the caller returns it without its content.
     *
     * @param responseData The response data, with its content length.
     * @param maxLength The maximum content length in bytes.
     * @param url The url to report.
     * @throws MaxLengthExceededException If the resource is too long and its content is not to be skipped.
     */
    protected void checkContentLength(final ResponseData responseData, final long maxLength, final String url) {
        if (responseData.getContentLength() > maxLength) {
            if (!skipContentOverMaxLength) {
                throw createMaxLengthExceededException(responseData.getContentLength(), maxLength, url);
            }
            responseData.setOverMaxContentLength(true);
        }
    }

    /**
     * Creates the exception that rejects a resource over the content length limit.
     *
     * @param contentLength The content length of the resource.
     * @param maxLength The maximum content length in bytes.
     * @param url The url to report.
     * @return The exception.
     */
    protected MaxLengthExceededException createMaxLengthExceededException(final long contentLength, final long maxLength,
            final String url) {
        return new MaxLengthExceededException(
                "The content length (" + contentLength + " byte) is over " + maxLength + " byte. The url is " + url);
    }

    /**
     * Performs a GET request with the request data.
     * The default implementation ignores the request headers and calls {@link #doGet(String)}.
     * {@link #execute(RequestData)} sends GET requests through this method, so a subclass that customizes GET
     * should override this method rather than {@link #doGet(String)}.
     * @param request The request data.
     * @return The ResponseData.
     */
    protected ResponseData doGet(final RequestData request) {
        return doGet(request.getUrl());
    }

    /**
     * Performs a GET request.
     * @param url The URL to request.
     * @return The ResponseData.
     */
    protected ResponseData doGet(final String url) {
        throw new CrawlerSystemException("GET method is not supported.");
    }

    /**
     * Performs a HEAD request.
     * @param url The URL to request.
     * @return The ResponseData.
     */
    protected ResponseData doHead(final String url) {
        throw new CrawlerSystemException("HEAD method is not supported.");
    }

    /**
     * Performs a POST request.
     * @param url The URL to request.
     * @return The ResponseData.
     */
    protected ResponseData doPost(final String url) {
        throw new CrawlerSystemException("POST method is not supported.");
    }

    /**
     * Creates a temporary file.
     * @param prefix The prefix string to be used in generating the file's name.
     * @param suffix The suffix string to be used in generating the file's name.
     * @param directory The directory in which the file is to be created, or null if the default temporary-file directory is to be used.
     * @return The created temporary file.
     */
    protected File createTempFile(final String prefix, final String suffix, final File directory) {
        try {
            final File tempFile = File.createTempFile(prefix, suffix, directory);
            tempFile.setReadable(false, false);
            tempFile.setReadable(true, true);
            tempFile.setWritable(false, false);
            tempFile.setWritable(true, true);
            return tempFile;
        } catch (final IOException e) {
            throw new CrawlerSystemException("Could not create a temp file.", e);
        }
    }

    /**
     * Sets the maximum cached content size.
     * @param maxCachedContentSize The maximum cached content size in bytes.
     */
    public void setMaxCachedContentSize(final long maxCachedContentSize) {
        this.maxCachedContentSize = maxCachedContentSize;
    }

    /**
     * Sets the access timeout.
     * @param accessTimeout The access timeout in seconds.
     */
    public void setAccessTimeout(final Integer accessTimeout) {
        this.accessTimeout = accessTimeout;
    }

    /**
     * Sets the maximum content length.
     * @param maxContentLength The maximum content length in bytes.
     */
    public void setMaxContentLength(final Long maxContentLength) {
        this.maxContentLength = maxContentLength;
    }

    /**
     * Sets whether a resource over the content length limit is returned without its content instead of being rejected.
     *
     * @param skipContentOverMaxLength true to skip the content
     */
    public void setSkipContentOverMaxLength(final boolean skipContentOverMaxLength) {
        this.skipContentOverMaxLength = skipContentOverMaxLength;
    }

    /**
     * Returns the file name of an HTTP response: the one that the Content-Disposition header declares, or else
     * that of the URL.
     *
     * @param contentDisposition the value of the Content-Disposition header, or null
     * @param url the URL of the response
     * @return the file name, or null if neither has one
     */
    protected String getHttpFileName(final String contentDisposition, final String url) {
        final String fileName = FileNameUtil.getFileNameFromContentDisposition(contentDisposition);
        return fileName != null ? fileName : getFileNameFromUrl(url);
    }

    /**
     * Returns the file name of an HTTP URL. Its percent-encoded bytes are read in {@code fileNameEncoding}
     * if it is set. Otherwise they are read in UTF-8, and if they are not UTF-8, in the charset that the URL queue
     * carries for the URL, which is that of the page that links to it. Bytes that none of them reads are left
     * as they are.
     *
     * @param url the URL
     * @return the file name, or null if the URL ends with a slash
     */
    protected String getFileNameFromUrl(final String url) {
        if (fileNameEncoding != null) {
            return FileNameUtil.getFileNameFromUrl(url, fileNameEncoding, Constants.UTF_8);
        }
        final UrlQueue<?> urlQueue = CrawlingParameterUtil.getUrlQueue();
        return FileNameUtil.getFileNameFromUrl(url, Constants.UTF_8, urlQueue != null ? urlQueue.getEncoding() : null);
    }

    /**
     * Sets the charset of the percent-encoded file name in a URL.
     *
     * @param fileNameEncoding the charset name
     */
    public void setFileNameEncoding(final String fileNameEncoding) {
        this.fileNameEncoding = fileNameEncoding;
    }
}
