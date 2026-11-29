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
package org.codelibs.fess.crawler.transformer.impl;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UnsupportedEncodingException;
import java.nio.file.Path;
import java.util.regex.Pattern;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.codelibs.core.exception.IORuntimeException;
import org.codelibs.fess.crawler.Constants;
import org.codelibs.fess.crawler.entity.AccessResultData;
import org.codelibs.fess.crawler.entity.ResponseData;
import org.codelibs.fess.crawler.entity.ResultData;
import org.codelibs.fess.crawler.exception.CrawlerSystemException;

/**
 * <p>
 * FileTransformer stores the content of a crawled resource as a file on the file system.
 * It extends HtmlTransformer and provides functionality to:
 * </p>
 * <ul>
 *     <li>Specify a base directory for storing files.</li>
 *     <li>Generate file paths from URLs, replacing special characters.</li>
 *     <li>Handle duplicated file paths by appending a counter.</li>
 *     <li>Store the file path in the result data.</li>
 *     <li>Retrieve the stored file as a File object.</li>
 * </ul>
 *
 * <p>
 * The class uses several configurable properties to customize the file storage behavior,
 * such as the base path, replacement strings for special characters in URLs,
 * the maximum number of duplicated paths to attempt, and the character set for encoding the file path.
 * </p>
 *
 * <p>
 * It handles potential exceptions during file creation and storage, throwing
 * {@link org.codelibs.fess.crawler.exception.CrawlerSystemException} in case of errors.
 * </p>
 *
 * <p>
 * The {@link #storeData(ResponseData, ResultData)} method is the main entry point for storing
 * the content of a crawled resource. The {@link #getData(AccessResultData)} method retrieves
 * the stored file path as a File object.
 * </p>
 */
public class FileTransformer extends HtmlTransformer {
    /** Logger instance for this class */
    private static final Logger logger = LogManager.getLogger(FileTransformer.class);

    /** Precompiled pattern for collapsing repeated slashes in {@link #getFilePath(String)}. */
    private static final Pattern SLASH_COLLAPSE_PATTERN = Pattern.compile("/+");

    /** Precompiled pattern for matching a trailing slash in {@link #getFilePath(String)}. */
    private static final Pattern TRAILING_SLASH_PATTERN = Pattern.compile("/$");

    /**
     * Constructs a new FileTransformer.
     */
    public FileTransformer() {
        // Default constructor
    }

    /**
     * A path to store downloaded files. The default path is a current
     * directory.
     */
    protected String path;

    /**
     * A string to replace ?.
     */
    protected String questionStr = "_QUEST_";

    /**
     * A string to replace :.
     */
    protected String colonStr = "_CLN_";

    /**
     * A string to replace ;.
     */
    protected String semicolonStr = "_SCLN_";

    /**
     * A string to replace &amp;.
     */
    protected String ampersandStr = "_AMP_";

    /** Maximum number of duplicated paths to attempt */
    protected int maxDuplicatedPath = 100;

    /** Character set name for encoding file paths */
    protected String charsetName = Constants.UTF_8;

    /**
     * A directory to store downloaded files.
     */
    protected File baseDir;

    /**
     * Creates a file with the specified path, handling directory creation and duplicate names.
     * <p>
     * The target (leaf) file is reserved atomically via {@link File#createNewFile()} so that,
     * even when this method is invoked concurrently by multiple crawler threads for the same
     * path, no two callers can ever be handed the same file to write into. This whole method
     * is synchronized so that the (cheap) directory/name resolution and reservation stay a
     * short critical section; the actual, potentially slow, content copy is performed by the
     * caller outside of any lock.
     * </p>
     *
     * @param path the file path to create
     * @return the reserved, empty file
     * @throws CrawlerSystemException if directory creation fails or a unique file could not be reserved
     */
    protected synchronized File createFile(final String path) {
        final String[] paths = path.split("/");
        File targetFile = baseDir;
        for (int i = 0; i < paths.length - 1; i++) {
            File file = new File(targetFile, paths[i]);
            if (file.exists()) {
                if (!file.isDirectory()) {
                    for (int j = 0; j < maxDuplicatedPath; j++) {
                        file = new File(targetFile, paths[i] + "_" + j);
                        if (!file.exists()) {
                            if (!file.mkdirs()) {
                                throw new CrawlerSystemException("Could not create " + file.getAbsolutePath());
                            }
                            break;
                        }
                        if (file.isDirectory()) {
                            break;
                        }
                    }
                }
            } else if (!file.mkdirs()) {
                throw new CrawlerSystemException("Could not create " + file.getAbsolutePath());
            }
            targetFile = file;
        }

        return reserveFile(targetFile, paths[paths.length - 1]);
    }

    /**
     * Atomically reserves a unique, empty file named {@code baseName} (or {@code baseName_N} on
     * collision) under {@code dir}, using {@link File#createNewFile()} so the existence check and
     * the creation happen as a single filesystem operation. This closes the check-then-act race
     * that would otherwise allow two threads to select the same target file.
     *
     * @param dir the directory in which to reserve the file
     * @param baseName the base file name, before any duplicate-avoidance suffix is appended
     * @return the newly created, empty file
     * @throws CrawlerSystemException if the file could not be created, or no unique name was
     *             available within {@link #maxDuplicatedPath} attempts
     */
    private File reserveFile(final File dir, final String baseName) {
        File file = new File(dir, baseName);
        try {
            if (file.createNewFile()) {
                return file;
            }
            for (int i = 0; i < maxDuplicatedPath; i++) {
                file = new File(dir, baseName + "_" + i);
                if (file.createNewFile()) {
                    return file;
                }
            }
        } catch (final IOException e) {
            throw new CrawlerSystemException("Could not create " + file.getAbsolutePath(), e);
        }
        throw new CrawlerSystemException("Could not create a unique file for " + new File(dir, baseName).getAbsolutePath());
    }

    /**
     * Stores response data as a file on the file system.
     * <p>
     * Only the target file reservation (see {@link #createFile(String)}) is synchronized; the
     * actual, potentially slow, content copy runs outside of any lock so that concurrent
     * crawler threads can write their files in parallel instead of serializing on this shared
     * transformer instance.
     * </p>
     *
     * @param responseData the response data to store
     * @param resultData the result data to populate with file information
     * @throws CrawlerSystemException if the target file cannot be reserved, or if the output file
     *             cannot be opened or closed. I/O errors raised while copying the response body are
     *             propagated as {@code IORuntimeException}, not wrapped here.
     */
    @Override
    public void storeData(final ResponseData responseData, final ResultData resultData) {
        resultData.setTransformerName(getName());

        initBaseDir();

        final String url = responseData.getUrl();
        final String path = getFilePath(url);

        final File file = createFile(path);
        boolean completed = false;

        try {
            try (final InputStream is = responseData.getResponseBody(); final OutputStream os = new FileOutputStream(file)) {
                try {
                    is.transferTo(os);
                } catch (final IOException e) {
                    throw new IORuntimeException(e);
                }
            }
            completed = true;
        } catch (final IOException e) {
            throw new CrawlerSystemException("Could not store " + file.getAbsolutePath(), e);
        } finally {
            if (!completed && file.exists() && !file.delete() && logger.isDebugEnabled()) {
                logger.debug("Could not delete incomplete file: {}", file.getAbsolutePath());
            }
        }

        final String storedPath = getRelativePath(file);
        try {
            resultData.setData(storedPath.getBytes(charsetName));
        } catch (final UnsupportedEncodingException e) {
            if (logger.isInfoEnabled()) {
                logger.info("Invalid charsetName: " + charsetName + ". Changed to " + Constants.UTF_8, e);
            }
            charsetName = Constants.UTF_8_CHARSET.name();
            resultData.setData(storedPath.getBytes(Constants.UTF_8_CHARSET));
        }
        resultData.setEncoding(charsetName);
    }

    /**
     * Returns a baseDir-relative path suitable for storing in {@link ResultData}.
     *
     * @param file stored file
     * @return baseDir-relative file path
     */
    protected String getRelativePath(final File file) {
        final Path basePath = baseDir.toPath().toAbsolutePath().normalize();
        final Path filePath = file.toPath().toAbsolutePath().normalize();
        return basePath.relativize(filePath).toString().replace(File.separatorChar, '/');
    }

    /**
     * Initializes the base directory for storing files.
     *
     * @throws CrawlerSystemException if directory creation fails
     */
    private void initBaseDir() {
        if (baseDir == null) {
            if (path == null) {
                // current directory
                baseDir = new File(".");
            } else {
                baseDir = new File(path);
                if (!baseDir.isDirectory() && !baseDir.mkdirs()) {
                    throw new CrawlerSystemException("Could not create " + baseDir.getAbsolutePath());
                }
            }
        }
    }

    /**
     * Generate a path from a url.
     *
     * @param url URL
     * @return path File path
     */
    protected String getFilePath(final String url) {
        String path = SLASH_COLLAPSE_PATTERN.matcher(url).replaceAll("/");
        path = path.replace("./", "").replace("../", "");
        path = TRAILING_SLASH_PATTERN.matcher(path).replaceAll("/index.html");
        return path.replace("?", questionStr).replace(":", colonStr).replace(";", semicolonStr).replace("&", ampersandStr);
    }

    /**
     * Returns data as a file path of String.
     *
     */
    @Override
    public Object getData(final AccessResultData<?> accessResultData) {
        // check transformer name
        if (!getName().equals(accessResultData.getTransformerName())) {
            throw new CrawlerSystemException(
                    "Transformer is invalid. Use " + accessResultData.getTransformerName() + ". This transformer is " + getName() + ".");
        }

        final byte[] data = accessResultData.getData();
        if (data == null) {
            return null;
        }
        final String encoding = accessResultData.getEncoding();
        String filePath;
        try {
            filePath = new String(data, encoding == null ? Constants.UTF_8 : encoding);
        } catch (final UnsupportedEncodingException e) {
            filePath = new String(data, Constants.UTF_8_CHARSET);
        }
        return new File(baseDir, filePath);
    }

    /**
     * Gets the base path for storing files.
     *
     * @return the base path
     */
    public String getPath() {
        return path;
    }

    /**
     * Sets the base path for storing files.
     *
     * @param path the base path to set
     */
    public void setPath(final String path) {
        this.path = path;
    }

    /**
     * Gets the replacement string for question marks in URLs.
     *
     * @return the question mark replacement string
     */
    public String getQuestionStr() {
        return questionStr;
    }

    /**
     * Sets the replacement string for question marks in URLs.
     *
     * @param questionStr the question mark replacement string to set
     */
    public void setQuestionStr(final String questionStr) {
        this.questionStr = questionStr;
    }

    /**
     * Gets the replacement string for colons in URLs.
     *
     * @return the colon replacement string
     */
    public String getColonStr() {
        return colonStr;
    }

    /**
     * Sets the replacement string for colons in URLs.
     *
     * @param colonStr the colon replacement string to set
     */
    public void setColonStr(final String colonStr) {
        this.colonStr = colonStr;
    }

    /**
     * Gets the replacement string for semicolons in URLs.
     *
     * @return the semicolon replacement string
     */
    public String getSemicolonStr() {
        return semicolonStr;
    }

    /**
     * Sets the replacement string for semicolons in URLs.
     *
     * @param semicolonStr the semicolon replacement string to set
     */
    public void setSemicolonStr(final String semicolonStr) {
        this.semicolonStr = semicolonStr;
    }

    /**
     * Gets the replacement string for ampersands in URLs.
     *
     * @return the ampersand replacement string
     */
    public String getAmpersandStr() {
        return ampersandStr;
    }

    /**
     * Sets the replacement string for ampersands in URLs.
     *
     * @param ampersandStr the ampersand replacement string to set
     */
    public void setAmpersandStr(final String ampersandStr) {
        this.ampersandStr = ampersandStr;
    }

    /**
     * Gets the maximum number of duplicated paths to attempt.
     *
     * @return the maximum duplicated path count
     */
    public int getMaxDuplicatedPath() {
        return maxDuplicatedPath;
    }

    /**
     * Sets the maximum number of duplicated paths to attempt.
     *
     * @param maxDuplicatedPath the maximum duplicated path count to set
     */
    public void setMaxDuplicatedPath(final int maxDuplicatedPath) {
        this.maxDuplicatedPath = maxDuplicatedPath;
    }

    /**
     * Gets the character set name used for encoding file paths.
     *
     * @return the character set name
     */
    public String getCharsetName() {
        return charsetName;
    }

    /**
     * Sets the charset name.
     * @param charsetName The charset name to set.
     */
    public void setCharsetName(final String charsetName) {
        this.charsetName = charsetName;
    }
}
