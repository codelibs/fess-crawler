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

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import javax.xml.xpath.XPathException;
import javax.xml.xpath.XPathNodes;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.codelibs.core.io.InputStreamUtil;
import org.codelibs.core.lang.StringUtil;
import org.codelibs.core.misc.Pair;
import org.codelibs.fess.crawler.Constants;
import org.codelibs.fess.crawler.builder.RequestDataBuilder;
import org.codelibs.fess.crawler.container.CrawlerContainer;
import org.codelibs.fess.crawler.entity.AccessResultData;
import org.codelibs.fess.crawler.entity.RequestData;
import org.codelibs.fess.crawler.entity.ResponseData;
import org.codelibs.fess.crawler.entity.ResultData;
import org.codelibs.fess.crawler.exception.CrawlerSystemException;
import org.codelibs.fess.crawler.exception.CrawlingAccessException;
import org.codelibs.fess.crawler.extractor.impl.TikaExtractor;
import org.codelibs.fess.crawler.helper.EncodingHelper;
import org.codelibs.fess.crawler.helper.UrlConvertHelper;
import org.codelibs.fess.crawler.util.CharUtil;
import org.codelibs.fess.crawler.util.UserInfoUtil;
import org.codelibs.fess.crawler.util.XPathAPI;
import org.codelibs.nekohtml.parsers.DOMParser;
import org.w3c.dom.Document;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;

import jakarta.annotation.Resource;

/**
 * The {@code HtmlTransformer} class is responsible for transforming HTML responses
 * during the crawling process. It extracts data, identifies child URLs, and handles
 * character set encoding.
 * <p>
 * This class extends {@link AbstractTransformer} and utilizes various helper classes
 * and components from the Fess Crawler framework, such as {@link CrawlerContainer},
 * {@link UrlConvertHelper}, and {@link EncodingHelper}.
 * </p>
 * <p>
 * The transformation process involves:
 * </p>
 * <ol>
 *   <li>Determining the character set encoding of the HTML content.</li>
 *   <li>Storing the HTML content as data in the {@link ResultData}.</li>
 *   <li>Extracting child URLs from the HTML content based on configured rules.</li>
 *   <li>Handling redirect URLs specified in the response headers.</li>
 * </ol>
 * <p>
 * The class also provides methods for configuring features and properties of the
 * underlying DOM parser, as well as defining rules for extracting child URLs
 * from specific HTML tags and attributes.
 * </p>
 *
 * <p>
 * <b>Configuration:</b>
 * </p>
 * <ul>
 *   <li><b>featureMap:</b> A map of features to be set on the DOM parser.</li>
 *   <li><b>propertyMap:</b> A map of properties to be set on the DOM parser.</li>
 *   <li><b>childUrlRuleMap:</b> A map of HTML tag names to attribute names, used
 *       to extract child URLs.</li>
 *   <li><b>defaultEncoding:</b> The default character encoding to use if none is
 *       specified in the HTML content.</li>
 *   <li><b>preloadSizeForCharset:</b> The number of bytes to read from the input
 *       stream to determine the character set encoding.</li>
 *   <li><b>invalidUrlPattern:</b> A regular expression pattern used to identify
 *       invalid URLs.</li>
 * </ul>
 *
 * <p>
 * <b>Usage:</b>
 * </p>
 * <p>
 * The {@code transform} method is the main entry point for transforming an HTML
 * response. It takes a {@link ResponseData} object as input and returns a
 * {@link ResultData} object containing the extracted data and child URLs.
 * </p>
 */
public class HtmlTransformer extends AbstractTransformer {

    /** Logger instance for this class */
    private static final Logger logger = LogManager.getLogger(HtmlTransformer.class);

    /**
     * Constructs a new HtmlTransformer.
     */
    public HtmlTransformer() {
        // Default constructor
    }

    /** Header name for location redirects. */
    protected static final String LOCATION_HEADER = "Location";

    /** The charset that a browser decodes a page declared as ISO-8859-1, US-ASCII or windows-1252 with. */
    private static final String WINDOWS_1252 = "windows-1252";

    /** Precompiled pattern for stripping a trailing {@code ;jsessionid=...} segment in {@link #normalizeUrl(String)}. */
    private static final Pattern JSESSIONID_PATTERN = Pattern.compile(";jsessionid=[a-zA-Z0-9\\.]*");

    /** Precompiled pattern for collapsing a single {@code /segment/../} in {@link #normalizeUrl(String)}. */
    private static final Pattern PARENT_PATH_PATTERN = Pattern.compile("/[^/]+/\\.\\./");

    /** Precompiled pattern for collapsing repeated slashes (except after a scheme colon) in {@link #normalizeUrl(String)}. */
    private static final Pattern MULTI_SLASH_PATTERN = Pattern.compile("([^:])/+");

    /**
     * Precompiled pattern for extracting a charset value from a content string in {@link #parseCharset(String)}.
     * <p>
     * Both spellings of the declaration are accepted: the {@code http-equiv="Content-Type"} form, where the
     * charset follows a {@code ;} inside the content type, and the HTML5 form, where {@code charset} is an
     * attribute of the {@code <meta>} tag on its own. Only the first was matched before, so a page using the
     * short form declared nothing as far as this class was concerned.
     * <p>
     * The charset is deliberately anchored to an opening {@code <meta} tag. The string it is matched against is
     * the first {@link #preloadSizeForCharset} bytes of the raw response body, which is neither parsed nor
     * guaranteed to be well-formed HTML, so without that anchor any occurrence of {@code charset=} in ordinary
     * body text (an article about character encodings, a code sample, ...) would be picked up as the declared
     * encoding of the whole document. Inside the tag the name has to start a word, so it cannot be picked out of
     * a longer attribute name.
     * <p>
     * The tag is delimited with {@code [^<>]*} rather than by matching a complete {@code <meta ...>} element on
     * purpose: {@code >} keeps the match from running past the end of the tag into the body, {@code <} stops it at
     * the next tag when the {@code <meta>} tag itself is malformed, and requiring neither a closing quote nor a
     * closing {@code >} still detects a declaration in a tag that the preload window cut in half. A negated
     * character class also matches line terminators, so attributes spread over several lines are handled.
     */
    private static final Pattern CHARSET_PATTERN =
            Pattern.compile("<meta\\s(?:[^<>]*?[\\s;])?charset *= *[\"']?([a-zA-Z0-9\\-_]+)", Pattern.CASE_INSENSITIVE);

    /** The crawler container for dependency injection. */
    @Resource
    protected CrawlerContainer crawlerContainer;

    /** Map of parser features to configure the DOM parser. */
    protected Map<String, String> featureMap = new HashMap<>();

    /** Map of parser properties to configure the DOM parser. */
    protected Map<String, String> propertyMap = new HashMap<>();

    /** Map of HTML tag names to attribute names for extracting child URLs. */
    protected Map<String, String> childUrlRuleMap = new LinkedHashMap<>();

    /** Default character encoding to use when none is specified. */
    protected String defaultEncoding;

    /** Number of bytes to read from input stream to determine character set encoding.
     * If you want to follow a html spec, use 512. */
    protected int preloadSizeForCharset = 2048;

    /**
     * Pattern for invalid URLs.
     */
    protected Pattern invalidUrlPattern = Pattern.compile("^\\s*javascript:|" //
            + "^\\s*mailto:|" //
            + "^\\s*irc:|" //
            + "^\\s*skype:|" //
            + "^\\s*about:|" + "^\\s*fscommand:|" //
            + "^\\s*aim:|" //
            + "^\\s*msnim:|" //
            + "^\\s*news:|" //
            + "^\\s*tel:|" //
            + "^\\s*unsaved:|" //
            + "^\\s*data:|" //
            + "^\\s*android-app:|" //
            + "^\\s*ios-app:|" //
            + "^\\s*callto:", Pattern.CASE_INSENSITIVE);

    /** Thread-local XPathAPI instance for thread-safe XPath operations. */
    private final ThreadLocal<XPathAPI> xpathAPI = new ThreadLocal<>();

    @Override
    public ResultData transform(final ResponseData responseData) {
        if (responseData == null || !responseData.hasResponseBody()) {
            throw new CrawlingAccessException("No response body.");
        }

        // encoding
        updateCharset(responseData);

        final ResultData resultData = new ResultData();
        resultData.setTransformerName(getName());

        try {
            // data
            storeData(responseData, resultData);

            if (isHtml(responseData) && !responseData.isNoFollow()) {
                // urls
                storeChildUrls(responseData, resultData);
            }
        } finally {
            xpathAPI.remove();
        }

        final Object redirectUrlObj = responseData.getMetaDataMap().get(LOCATION_HEADER);
        if (redirectUrlObj instanceof String) {
            final UrlConvertHelper urlConvertHelper = crawlerContainer.getComponent("urlConvertHelper");
            final String redirectUrl;
            if (urlConvertHelper != null) {
                redirectUrl = urlConvertHelper.convert(redirectUrlObj.toString());
            } else {
                logger.warn("urlConvertHelper is null.");
                redirectUrl = redirectUrlObj.toString();
            }
            resultData.addUrl(RequestDataBuilder.newRequestData().get().url(redirectUrl).build());
        }

        return resultData;
    }

    /**
     * Checks if the response data represents HTML content.
     *
     * @param responseData the response data to check
     * @return true if the content is HTML, false otherwise
     */
    protected boolean isHtml(final ResponseData responseData) {
        final String mimeType = responseData.getMimeType();
        if ("text/html".equals(mimeType) || "application/xhtml+xml".equals(mimeType)) {
            return true;
        }
        return false;
    }

    /**
     * Adds a rule for extracting child URLs from HTML tags.
     *
     * @param tagName the HTML tag name
     * @param attrName the attribute name to extract URLs from
     */
    public void addChildUrlRule(final String tagName, final String attrName) {
        if (StringUtil.isNotBlank(tagName) && StringUtil.isNotBlank(attrName)) {
            childUrlRuleMap.put(tagName, attrName);
        }
    }

    /**
     * Gets the XPath API instance for this thread.
     *
     * @return the XPath API instance
     */
    protected XPathAPI getXPathAPI() {
        XPathAPI cachedXPathAPI = xpathAPI.get();
        if (cachedXPathAPI == null) {
            cachedXPathAPI = new XPathAPI();
            xpathAPI.set(cachedXPathAPI);
        }
        return cachedXPathAPI;
    }

    /**
     * Stores child URLs found in the HTML content.
     * <p>
     * This parses the response body into a DOM {@link Document} and delegates the
     * actual extraction to {@link #storeChildUrls(ResponseData, ResultData, Document)}.
     * </p>
     *
     * @param responseData the response data containing the HTML content
     * @param resultData the result data to store child URLs in
     * @throws CrawlingAccessException if URL extraction fails
     */
    protected void storeChildUrls(final ResponseData responseData, final ResultData resultData) {
        try (final InputStream is = responseData.getResponseBody()) {
            final DOMParser parser = getDomParser();
            parser.parse(new InputSource(is));
            final Document document = parser.getDocument();
            storeChildUrls(responseData, resultData, document);
        } catch (final CrawlerSystemException e) {
            throw e;
        } catch (final Exception e) {
            throw new CrawlerSystemException("Could not store data.", e);
        }
    }

    /**
     * Stores child URLs found in the given, already-parsed DOM document.
     * <p>
     * This overload lets a caller that has already parsed the response body into a
     * {@link Document} (for example, to also perform XPath-based content extraction)
     * reuse that document instead of causing {@link #storeChildUrls(ResponseData, ResultData)}
     * to parse the same content a second time.
     * </p>
     *
     * @param responseData the response data containing the HTML content
     * @param resultData the result data to store child URLs in
     * @param document the pre-parsed DOM document to extract child URLs from
     * @throws MalformedURLException if the response URL or the resolved base URL is malformed
     */
    protected void storeChildUrls(final ResponseData responseData, final ResultData resultData, final Document document)
            throws MalformedURLException {
        // base href
        final String baseHref = getBaseHref(document);
        URL url;
        try {
            if (baseHref == null) {
                url = new URL(responseData.getUrl());
            } else {
                url = new URL(new URL(responseData.getUrl()), baseHref);
            }
        } catch (final Exception e) {
            url = new URL(responseData.getUrl());
        }
        final URL baseUrl = url;
        getChildUrlRules(responseData, resultData).forEach(entry -> {
            List<RequestData> requestDataList = new ArrayList<>();
            for (final String childUrl : getUrlFromTagAttribute(baseUrl, document, entry.getFirst(), entry.getSecond(),
                    responseData.getCharSet())) {
                requestDataList.add(RequestDataBuilder.newRequestData().get().url(childUrl).build());
            }
            requestDataList = convertChildUrlList(requestDataList);
            resultData.addAllUrl(requestDataList);
        });

        resultData.addAllUrl(responseData.getChildUrlSet());

        final RequestData requestData = responseData.getRequestData();
        resultData.removeUrl(requestData);
        resultData.removeUrl(getDuplicateUrl(requestData));
    }

    /**
     * Gets the child URL extraction rules as a stream of tag-attribute pairs.
     *
     * @param responseData the response data
     * @param resultData the result data
     * @return a stream of tag-attribute pairs
     */
    protected Stream<Pair<String, String>> getChildUrlRules(final ResponseData responseData, final ResultData resultData) {
        return childUrlRuleMap.entrySet().stream().map(e -> new Pair<>(e.getKey(), e.getValue()));
    }

    /**
     * Converts child URLs using the URL convert helper.
     *
     * @param requestDataList the list of request data to convert
     * @return the converted list of request data
     */
    protected List<RequestData> convertChildUrlList(final List<RequestData> requestDataList) {
        try {
            final UrlConvertHelper urlConvertHelper = crawlerContainer.getComponent("urlConvertHelper");
            for (final RequestData requestData : requestDataList) {
                requestData.setUrl(urlConvertHelper.convert(requestData.getUrl()));
            }
            return requestDataList;
        } catch (final Exception e) {
            if (logger.isDebugEnabled()) {
                logger.debug("Failed to convert child URLs.", e);
            }
        }
        return requestDataList;
    }

    /**
     * Stores the response data content in the result data.
     *
     * @param responseData the response data containing the content
     * @param resultData the result data to store the content in
     * @throws CrawlerSystemException if storing data fails
     */
    protected void storeData(final ResponseData responseData, final ResultData resultData) {
        try (final InputStream is = responseData.getResponseBody()) {
            final byte[] data = InputStreamUtil.getBytes(is);
            resultData.setData(data);
            resultData.setEncoding(responseData.getCharSet());
        } catch (final CrawlerSystemException e) {
            throw e;
        } catch (final Exception e) {
            throw new CrawlerSystemException("Could not store data.", e);
        }
    }

    /**
     * Updates the character set of the response data by detecting it from the content.
     * <p>
     * A charset declared by the page itself wins. Without one, the charset the client reported, such as the
     * one of the Content-Type header, or else {@link #defaultEncoding}, or UTF-8 if that is not set either,
     * is only a hint, and the bytes of the page decide, the same as for a text read by
     * {@link TikaExtractor}: the hint is kept when the bytes agree with it or are plain ASCII, and the
     * charset the bytes are in is taken when they do not. An HTTP client reports UTF-8 for a response whose
     * Content-Type has no charset, so the hint cannot be trusted any more than the one of a local file. A Western
     * hint that a browser decodes as windows-1252 is kept against another single-byte charset, see
     * {@link #keepDeclaredWesternCharset(String, String)}.
     *
     * @param responseData the response data to update
     */
    protected void updateCharset(final ResponseData responseData) {
        try (final InputStream is = responseData.getResponseBody()) {
            final String encoding = loadCharset(is);
            if (encoding == null) {
                final String reported = responseData.getCharSet() != null ? responseData.getCharSet()
                        : defaultEncoding != null ? defaultEncoding : Constants.UTF_8;
                final String hint = isSupportedCharset(reported) ? reported : Constants.UTF_8;
                responseData.setCharSet(keepDeclaredWesternCharset(hint, detectCharset(responseData, hint)));
            } else {
                // the page is written with the extension characters of Windows even when it declares Shift_JIS
                responseData.setCharSet(TikaExtractor.decodeAs(encoding.trim()));
            }

            if (!isSupportedCharset(responseData.getCharSet())) {
                responseData.setCharSet(Constants.UTF_8);
            }
        } catch (final CrawlerSystemException e) {
            throw e;
        } catch (final Exception e) {
            throw new CrawlerSystemException("Could not load response data: " + UserInfoUtil.removeUserInfo(responseData.getUrl()), e);
        }
    }

    /**
     * Returns the charset to decode a page with when the client reported, or the default encoding is, a Western charset
     * that a browser decodes as windows-1252 (ISO-8859-1, US-ASCII or windows-1252 itself) and the detector took the bytes
     * for another single-byte charset.
     * <p>
     * Every byte is valid in a single-byte charset, so the detector can only guess one from the letters, and it takes a
     * short Western text for IBM852, windows-1250 or x-MacRoman, which decode the curly quotes, the dashes and the oe
     * ligature of windows-1252 in 0x80-0x9F as other letters. Such a guess does not override the declared charset, which
     * is decoded as windows-1252, the same as a charset declared in a {@code <meta>} tag. A multi-byte charset, such as
     * UTF-8, Shift_JIS or EUC-JP, is recognised by the structure of its bytes and is still taken: a web server may add
     * ISO-8859-1 to a Content-Type header by default.
     *
     * @param hint the charset the client reported, or the default encoding
     * @param detected the charset detected from the bytes
     * @return the charset to decode the page with
     */
    protected String keepDeclaredWesternCharset(final String hint, final String detected) {
        if (hint.equalsIgnoreCase(detected)) {
            return detected;
        }
        final String declared = TikaExtractor.decodeAs(hint);
        if (WINDOWS_1252.equalsIgnoreCase(declared) && isSingleByteCharset(detected)) {
            return declared;
        }
        return detected;
    }

    private static boolean isSingleByteCharset(final String charsetName) {
        try {
            return Charset.forName(charsetName).newEncoder().maxBytesPerChar() <= 1.0f;
        } catch (final IllegalArgumentException | UnsupportedOperationException e) {
            return false;
        }
    }

    /**
     * Detects the character set of a page that declares none from its bytes.
     *
     * @param responseData the response data of the page
     * @param hint the supported character set to use when the bytes do not tell
     * @return the detected character set name, or the hint if it cannot be detected
     */
    protected String detectCharset(final ResponseData responseData, final String hint) {
        try (final BufferedInputStream bis = new BufferedInputStream(responseData.getResponseBody())) {
            final Charset detected = TikaExtractor.detectCharset(bis, hint);
            if (detected != null) {
                if (logger.isDebugEnabled()) {
                    logger.debug("Detected charset: {} (hint={}, url={})", detected, hint,
                            UserInfoUtil.removeUserInfo(responseData.getUrl()));
                }
                return detected.name();
            }
        } catch (final IOException e) {
            throw new CrawlingAccessException("Could not load a content.", e);
        }
        return hint;
    }

    /**
     * Checks if the specified charset is supported.
     *
     * @param charsetName the charset name to check
     * @return true if the charset is supported, false otherwise
     */
    protected boolean isSupportedCharset(final String charsetName) {
        if (charsetName == null) {
            return false;
        }
        try {
            Charset.forName(charsetName);
        } catch (final Exception e) {
            return false;
        }
        return true;
    }

    /**
     * Loads and detects the character set from the input stream.
     *
     * @param inputStream the input stream to read from
     * @return the detected character set name, or null if not found
     * @throws CrawlingAccessException if an error occurs while reading the content
     */
    protected String loadCharset(final InputStream inputStream) {
        BufferedInputStream bis = null;
        String encoding = null;
        try {
            bis = new BufferedInputStream(inputStream);
            final byte[] buffer = new byte[preloadSizeForCharset];
            final int size = bis.read(buffer);
            if (size != -1) {
                final String content = new String(buffer, 0, size);
                encoding = parseCharset(content);
            }
        } catch (final IOException e) {
            throw new CrawlingAccessException("Could not load a content.", e);
        }

        return normalizeEncoding(encoding);
    }

    /**
     * Normalizes the encoding name using the encoding helper.
     *
     * @param encoding the encoding name to normalize
     * @return the normalized encoding name
     */
    protected String normalizeEncoding(final String encoding) {
        try {
            final EncodingHelper encodingHelper = crawlerContainer.getComponent("encodingHelper");
            return encodingHelper.normalize(encoding);
        } catch (final Exception e) {
            // NOP
        }
        return encoding;
    }

    /**
     * Parses the charset from the content string.
     * <p>
     * Only a {@code charset} parameter declared inside a {@code <meta>} tag, such as
     * {@code <meta http-equiv="Content-Type" content="text/html; charset=UTF-8">}, is recognized. An occurrence
     * elsewhere in the content, for example in body text, is ignored. The HTML5 short form
     * {@code <meta charset="...">} is not recognized because it carries no {@code ;} separator.
     *
     * @param content the content to parse
     * @return the parsed charset name, or null if not found
     */
    protected String parseCharset(final String content) {
        final Matcher matcher = CHARSET_PATTERN.matcher(content);
        if (matcher.find()) {
            return matcher.group(1);
        }
        return null;
    }

    /**
     * Gets a duplicate URL by adding or removing a trailing slash.
     *
     * @param requestData the request data to create a duplicate for
     * @return the request data with the duplicate URL
     */
    protected RequestData getDuplicateUrl(final RequestData requestData) {
        final String url = requestData.getUrl();
        if (url.endsWith("/")) {
            requestData.setUrl(url.substring(0, url.length() - 1));
        } else {
            requestData.setUrl(url + "/");
        }
        return requestData;
    }

    /**
     * Creates and configures a DOM parser with the specified features and properties.
     *
     * @return a configured DOM parser
     * @throws CrawlerSystemException if the parser configuration is invalid
     */
    protected DOMParser getDomParser() {
        try {
            final DOMParser parser = new DOMParser();
            // feature
            for (final Map.Entry<String, String> entry : featureMap.entrySet()) {
                parser.setFeature(entry.getKey(), "true".equalsIgnoreCase(entry.getValue()));
            }

            // property
            for (final Map.Entry<String, String> entry : propertyMap.entrySet()) {
                parser.setProperty(entry.getKey(), entry.getValue());
            }

            return parser;
        } catch (final Exception e) {
            throw new CrawlerSystemException("Invalid parser configuration.", e);
        }
    }

    /**
     * Gets the base href from the document's BASE tag.
     *
     * @param document the document to extract base href from
     * @return the base href URL, or null if not found
     */
    protected String getBaseHref(final Document document) {
        try {
            final XPathNodes list = getXPathAPI().selectNodeList(document, "//BASE");
            if (list.size() > 0) {
                final Node node = list.get(0);
                final Node attrNode = node.getAttributes().getNamedItem("href");
                if (attrNode != null) {
                    String attrValue = attrNode.getNodeValue();
                    if (StringUtil.isNotBlank(attrValue)) {
                        // if starting with www, append a protocol
                        if (attrValue.startsWith("www.")) {
                            attrValue = "http://" + attrValue;
                        }
                        return attrValue;
                    }
                }
            }
        } catch (final Exception e) {
            logger.warn("Could not get a base tag. ", e);
        }
        return null;
    }

    /**
     * Extracts URLs from HTML tag attributes using XPath.
     *
     * @param url the base URL for resolving relative URLs
     * @param document the document to extract URLs from
     * @param xpath the XPath expression to select elements
     * @param attr the attribute name to extract URLs from
     * @param encoding the character encoding to use
     * @return a list of extracted URLs
     */
    protected List<String> getUrlFromTagAttribute(final URL url, final Document document, final String xpath, final String attr,
            final String encoding) {
        if (logger.isDebugEnabled()) {
            logger.debug("Base URL: {}", UserInfoUtil.removeUserInfo(url.toExternalForm()));
        }
        final List<String> urlList = new ArrayList<>();
        try {
            final XPathNodes list = getXPathAPI().selectNodeList(document, xpath);
            for (int i = 0; i < list.size(); i++) {
                final Node node = list.get(i);
                final Node attrNode = node.getAttributes().getNamedItem(attr);
                if (attrNode != null) {
                    final String attrValue = attrNode.getNodeValue();
                    if (isValidPath(attrValue)) {
                        addChildUrlFromTagAttribute(urlList, url, attrValue, encoding);
                    }
                }
            }
        } catch (final XPathException e) {
            logger.warn("Could not get urls: (" + xpath + ", " + attr + ")", e);
        }
        return urlList;
    }

    /**
     * Adds a child URL to the URL list after processing and validation.
     *
     * @param urlList the list to add the URL to
     * @param url the base URL for resolving relative URLs
     * @param attrValue the attribute value containing the URL
     * @param encoding the character encoding to use
     */
    protected void addChildUrlFromTagAttribute(final List<String> urlList, final URL url, final String attrValue, final String encoding) {
        try {
            final String childUrlValue = attrValue.trim();
            final URL childUrl =
                    childUrlValue.startsWith("?") ? new URL(url.toExternalForm() + childUrlValue) : new URL(url, childUrlValue);
            String childUrlStr = childUrl.toExternalForm();
            final String path = childUrl.getPath();
            if (path != null && path.startsWith("/../")) {
                String normalizedPath = path;
                while (normalizedPath.startsWith("/../")) {
                    normalizedPath = normalizedPath.substring(3);
                }
                if (!normalizedPath.startsWith("/")) {
                    normalizedPath = "/" + normalizedPath;
                }
                childUrlStr = childUrl.getProtocol() + "://" + childUrl.getAuthority() + normalizedPath;
                if (childUrl.getQuery() != null) {
                    childUrlStr += "?" + childUrl.getQuery();
                }
            }
            final String u = encodeUrl(normalizeUrl(childUrlStr), encoding);
            if (logger.isDebugEnabled()) {
                logger.debug("{} -> {}", attrValue, u);
            }
            if (StringUtil.isNotBlank(u)) {
                if (logger.isDebugEnabled()) {
                    logger.debug("Add Child: {}", u);
                }
                urlList.add(u);
            } else if (logger.isDebugEnabled()) {
                logger.debug("Skip Child: {}", u);
            }
        } catch (final MalformedURLException e) {
            logger.warn("Malformed URL: {}", attrValue, e);
        }
    }

    /**
     * Encodes a URL using the specified character encoding.
     *
     * @param url the URL to encode
     * @param enc the character encoding to use
     * @return the encoded URL
     */
    protected String encodeUrl(final String url, final String enc) {
        if (StringUtil.isBlank(url) || StringUtil.isBlank(enc)) {
            return url;
        }

        final StringBuilder buf = new StringBuilder(url.length() + 100);
        for (int i = 0; i < url.length(); i++) {
            final char c = url.charAt(i);
            if (CharUtil.isUrlChar(c)) {
                buf.append(c);
            } else {
                // both halves of a surrogate pair are encoded together
                final String s = Character.toString(url.codePointAt(i));
                i += s.length() - 1;
                try {
                    buf.append(URLEncoder.encode(s, enc));
                } catch (final UnsupportedEncodingException e) {
                    // NOP
                }
            }
        }
        return buf.toString();
    }

    /**
     * Normalizes a URL by removing fragments, resolving relative paths, and cleaning up.
     *
     * @param u the URL to normalize
     * @return the normalized URL
     */
    protected String normalizeUrl(final String u) {
        if (u == null) {
            return null;
        }

        // trim
        String url = u.trim();

        int idx = url.indexOf('#');
        if (idx >= 0) {
            url = url.substring(0, idx);
        }

        url = url.replace("/./", "/");

        idx = url.indexOf(";jsessionid");
        if (idx >= 0) {
            url = JSESSIONID_PATTERN.matcher(url).replaceFirst("");
        }

        if (url.indexOf(' ') >= 0) {
            url = url.replace(" ", "%20");
        }

        String oldUrl = null;
        while (url.indexOf("/../") >= 0 && !url.equals(oldUrl)) {
            oldUrl = url;
            final Matcher matcher = PARENT_PATH_PATTERN.matcher(url);
            if (matcher.find()) {
                url = matcher.replaceFirst("/");
            }
        }

        return MULTI_SLASH_PATTERN.matcher(url).replaceAll("$1/");
    }

    /**
     * Checks if a path is valid for crawling (not a JavaScript, mailto, or other invalid URL).
     *
     * @param path the path to validate
     * @return true if the path is valid, false otherwise
     */
    protected boolean isValidPath(final String path) {
        if (StringUtil.isBlank(path)) {
            return false;
        }

        final Matcher matcher = invalidUrlPattern.matcher(path);
        if (matcher.find()) {
            return false;
        }

        return true;
    }

    /**
     * Adds a parser feature configuration.
     *
     * @param key the feature key
     * @param value the feature value
     * @throws CrawlerSystemException if key or value is null
     */
    public void addFeature(final String key, final String value) {
        if (StringUtil.isBlank(key) || StringUtil.isBlank(value)) {
            throw new CrawlerSystemException("HTML parser feature key or value is null or blank. Both key and value are required.");
        }

        featureMap.put(key, value);
    }

    /**
     * Adds a parser property configuration.
     *
     * @param key the property key
     * @param value the property value
     * @throws CrawlerSystemException if key or value is null
     */
    public void addProperty(final String key, final String value) {
        if (StringUtil.isBlank(key) || StringUtil.isBlank(value)) {
            throw new CrawlerSystemException("HTML parser property key or value is null or blank. Both key and value are required.");
        }

        propertyMap.put(key, value);
    }

    /**
     * Returns data as HTML content of String.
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
        try {
            return new String(data, encoding == null ? Constants.UTF_8 : encoding);
        } catch (final UnsupportedEncodingException e) {
            if (logger.isInfoEnabled()) {
                logger.info("Invalid charsetName: " + encoding + ". Changed to " + Constants.UTF_8, e);
            }
            return new String(data, Constants.UTF_8_CHARSET);
        }
    }

    /**
     * Gets the map of parser features.
     *
     * @return the feature map
     */
    public Map<String, String> getFeatureMap() {
        return featureMap;
    }

    /**
     * Sets the map of parser features.
     *
     * @param featureMap the feature map to set
     */
    public void setFeatureMap(final Map<String, String> featureMap) {
        this.featureMap = featureMap;
    }

    /**
     * Gets the map of parser properties.
     *
     * @return the property map
     */
    public Map<String, String> getPropertyMap() {
        return propertyMap;
    }

    /**
     * Sets the map of parser properties.
     *
     * @param propertyMap the property map to set
     */
    public void setPropertyMap(final Map<String, String> propertyMap) {
        this.propertyMap = propertyMap;
    }

    /**
     * Gets the map of child URL extraction rules.
     *
     * @return the child URL rule map
     */
    public Map<String, String> getChildUrlRuleMap() {
        return childUrlRuleMap;
    }

    /**
     * Sets the map of child URL extraction rules.
     *
     * @param childUrlRuleMap the child URL rule map to set
     */
    public void setChildUrlRuleMap(final Map<String, String> childUrlRuleMap) {
        this.childUrlRuleMap = childUrlRuleMap;
    }

    /**
     * Gets the default character encoding.
     *
     * @return the default encoding
     */
    public String getDefaultEncoding() {
        return defaultEncoding;
    }

    /**
     * Sets the default character encoding.
     *
     * @param defaultEncoding the default encoding to set
     */
    public void setDefaultEncoding(final String defaultEncoding) {
        this.defaultEncoding = defaultEncoding;
    }

    /**
     * Gets the preload size for charset detection.
     *
     * @return the preload size in bytes
     */
    public int getPreloadSizeForCharset() {
        return preloadSizeForCharset;
    }

    /**
     * Sets the preload size for charset detection.
     *
     * @param preloadSizeForCharset the preload size in bytes to set
     */
    public void setPreloadSizeForCharset(final int preloadSizeForCharset) {
        this.preloadSizeForCharset = preloadSizeForCharset;
    }

    /**
     * Gets the pattern for matching invalid URLs.
     *
     * @return the invalid URL pattern
     */
    public Pattern getInvalidUrlPattern() {
        return invalidUrlPattern;
    }

    /**
     * Sets the pattern for matching invalid URLs.
     *
     * @param invalidUrlPattern the invalid URL pattern to set
     */
    public void setInvalidUrlPattern(final Pattern invalidUrlPattern) {
        this.invalidUrlPattern = invalidUrlPattern;
    }
}
