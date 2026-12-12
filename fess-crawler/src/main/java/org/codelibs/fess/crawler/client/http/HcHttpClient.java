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
package org.codelibs.fess.crawler.client.http;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.Charset;
import java.nio.charset.IllegalCharsetNameException;
import java.util.Locale;
import java.util.regex.Pattern;

import org.apache.commons.io.input.BoundedInputStream;
import org.codelibs.core.lang.StringUtil;
import org.codelibs.fess.crawler.client.AbstractCrawlerClient;
import org.codelibs.fess.crawler.exception.CrawlingAccessException;
import org.codelibs.fess.crawler.exception.MaxLengthExceededException;

/**
 * HcHttpClient is the abstract base class for HTTP client implementations
 * using Apache HttpComponents. This class provides common constants and
 * configurations shared between HC4 and HC5 implementations.
 *
 * <p>Key properties and configurations:</p>
 * <ul>
 *   <li>CONNECTION_TIMEOUT_PROPERTY: Connection timeout setting.</li>
 *   <li>SO_TIMEOUT_PROPERTY: Socket timeout setting.</li>
 *   <li>PROXY_HOST_PROPERTY: Proxy host setting.</li>
 *   <li>PROXY_PORT_PROPERTY: Proxy port setting.</li>
 *   <li>SOCKS_PROXY_HOST_PROPERTY: SOCKS proxy host setting (Hc5HttpClient only).</li>
 *   <li>SOCKS_PROXY_PORT_PROPERTY: SOCKS proxy port setting (Hc5HttpClient only).</li>
 *   <li>PROXY_AUTH_SCHEME_PROPERTY: Proxy authentication scheme.</li>
 *   <li>PROXY_CREDENTIALS_PROPERTY: Proxy credentials, as a WebAuthenticationConfig.</li>
 *   <li>NON_PROXY_HOSTS_PROPERTY: Hosts connected to directly, bypassing the proxy.</li>
 *   <li>USER_AGENT_PROPERTY: User agent string.</li>
 *   <li>ROBOTS_TXT_ENABLED_PROPERTY: Enable or disable robots.txt parsing.</li>
 *   <li>ROBOTS_TXT_ALLOW_ON_UNAVAILABLE_PROPERTY: Allow every URL of a site whose robots.txt is unavailable.</li>
 *   <li>ROBOTS_TXT_MAX_RETRIES_PROPERTY: Retries after the first failed robots.txt fetch before giving up on the site.</li>
 *   <li>AUTHENTICATIONS_PROPERTY: Web authentications.</li>
 *   <li>REQUEST_HEADERS_PROPERTY: Custom request headers.</li>
 *   <li>REDIRECTS_ENABLED: Enable or disable HTTP redirects.</li>
 *   <li>COOKIES_PROPERTY: Cookie settings.</li>
 *   <li>AUTH_SCHEME_PROVIDERS_PROPERTY: Authentication scheme providers.</li>
 *   <li>IGNORE_SSL_CERTIFICATE_PROPERTY: Ignore SSL certificate validation.</li>
 *   <li>DEFAULT_MAX_CONNECTION_PER_ROUTE_PROPERTY: Default maximum connections per route.</li>
 *   <li>MAX_TOTAL_CONNECTION_PROPERTY: Maximum total connections.</li>
 *   <li>TIME_TO_LIVE_TIME_UNIT_PROPERTY: Time to live unit for connections.</li>
 *   <li>TIME_TO_LIVE_PROPERTY: Time to live for connections.</li>
 * </ul>
 *
 * @author shinsuke
 */
public abstract class HcHttpClient extends AbstractCrawlerClient {

    /** Matches the scheme of an absolute URL. */
    private static final Pattern SCHEME_PATTERN = Pattern.compile("^[a-zA-Z][a-zA-Z0-9+.-]*:");

    /** Matches the ".." segments which resolving a reference leaves above the root of a URL. */
    private static final Pattern ABOVE_ROOT_PATTERN = Pattern.compile("^([^/?#]+//[^/?#]*)(?:/\\.\\.)+(?:/|(?=[?#])|$)");

    /** Property name for connection timeout setting */
    public static final String CONNECTION_TIMEOUT_PROPERTY = "connectionTimeout";

    /** Property name for socket timeout setting */
    public static final String SO_TIMEOUT_PROPERTY = "soTimeout";

    /** Property name for proxy host setting */
    public static final String PROXY_HOST_PROPERTY = "proxyHost";

    /** Property name for proxy port setting */
    public static final String PROXY_PORT_PROPERTY = "proxyPort";

    /**
     * Property name for SOCKS proxy host setting. Only {@link Hc5HttpClient} honours it, and the SOCKS
     * proxy is used without authentication.
     */
    public static final String SOCKS_PROXY_HOST_PROPERTY = "socksProxyHost";

    /** Property name for SOCKS proxy port setting. Only {@link Hc5HttpClient} honours it. */
    public static final String SOCKS_PROXY_PORT_PROPERTY = "socksProxyPort";

    /** Property name for proxy authentication scheme setting */
    public static final String PROXY_AUTH_SCHEME_PROPERTY = "proxyAuthScheme";

    /**
     * Property name for proxy credentials setting.
     * The value is a {@code WebAuthenticationConfig} carrying the credentials to authenticate with the
     * proxy; credentials of the underlying HTTP library are accepted as well.
     */
    public static final String PROXY_CREDENTIALS_PROPERTY = "proxyCredentials";

    /**
     * Property name for the hosts connected to directly, bypassing the proxy.
     * The value has the format of the {@code http.nonProxyHosts} system property: host names separated
     * by {@code |}, each of which may start or end with {@code *} as a wildcard. When it is not set,
     * the {@code http.nonProxyHosts} system property is used.
     */
    public static final String NON_PROXY_HOSTS_PROPERTY = "nonProxyHosts";

    /** System property the hosts to bypass the proxy for are read from when NON_PROXY_HOSTS_PROPERTY is not set */
    protected static final String NON_PROXY_HOSTS_SYSTEM_PROPERTY = "http.nonProxyHosts";

    /** Property name for user agent setting */
    public static final String USER_AGENT_PROPERTY = "userAgent";

    /** Property name for robots.txt enabled setting */
    public static final String ROBOTS_TXT_ENABLED_PROPERTY = "robotsTxtEnabled";

    /**
     * Property name for whether an unavailable robots.txt (429, 5xx or a network error) allows every URL of the site
     * at once. The default is false: the URL is retried later and the site is given up when the first fetch and
     * {@link #ROBOTS_TXT_MAX_RETRIES_PROPERTY} retries after it have all failed.
     */
    public static final String ROBOTS_TXT_ALLOW_ON_UNAVAILABLE_PROPERTY = "robotsTxtAllowOnUnavailable";

    /**
     * Property name for the number of retries after the first failed robots.txt fetch; when they fail as well, no URL of
     * the site is crawled. The default is the value of the crawler context.
     */
    public static final String ROBOTS_TXT_MAX_RETRIES_PROPERTY = "robotsTxtMaxRetries";

    /** Property name for web authentications setting */
    public static final String AUTHENTICATIONS_PROPERTY = "webAuthentications";

    /** Property name for request headers setting */
    public static final String REQUEST_HEADERS_PROPERTY = "requestHeaders";

    /** Property name for redirects enabled setting */
    public static final String REDIRECTS_ENABLED = "redirectsEnabled";

    /** Property name for cookies setting */
    public static final String COOKIES_PROPERTY = "cookies";

    /** Property name for authentication scheme providers setting */
    public static final String AUTH_SCHEME_PROVIDERS_PROPERTY = "authSchemeProviders";

    /** Property name for ignore SSL certificate setting */
    public static final String IGNORE_SSL_CERTIFICATE_PROPERTY = "ignoreSslCertificate";

    /** Property name for default maximum connections per route setting */
    public static final String DEFAULT_MAX_CONNECTION_PER_ROUTE_PROPERTY = "defaultMaxConnectionPerRoute";

    /** Property name for maximum total connections setting */
    public static final String MAX_TOTAL_CONNECTION_PROPERTY = "maxTotalConnection";

    /** Property name for time to live time unit setting */
    public static final String TIME_TO_LIVE_TIME_UNIT_PROPERTY = "timeToLiveTimeUnit";

    /** Property name for time to live setting */
    public static final String TIME_TO_LIVE_PROPERTY = "timeToLive";

    /**
     * Constructs a new HcHttpClient.
     */
    protected HcHttpClient() {
        // Default constructor
    }

    /**
     * Returns {@code value + 1} for use as a {@link org.apache.commons.io.input.BoundedInputStream}
     * max-count that permits reading one byte past a configured size limit so the caller can detect
     * an over-limit body. When {@code value} is {@link Long#MAX_VALUE}, returns {@code Long.MAX_VALUE}
     * unchanged instead of overflowing to a negative number, which {@code BoundedInputStream} treats
     * as "unbounded" -- silently disabling the cap.
     *
     * @param value the configured size limit in bytes
     * @return {@code value + 1}, or {@code Long.MAX_VALUE} if incrementing would overflow
     */
    protected static long incrementWithoutOverflow(final long value) {
        return value == Long.MAX_VALUE ? Long.MAX_VALUE : value + 1L;
    }

    /**
     * Parses a declared {@code Content-Length} header value for the pre-download max-length
     * precheck, tolerating a value that is missing, blank, not a valid number, or outside the
     * range of a non-negative {@code long}.
     * <p>
     * A malformed or hostile {@code Content-Length} header (e.g. {@code "abc"}) must never cause
     * the URL to fail: on {@link NumberFormatException} this method treats the declared length as
     * "unknown" and returns {@code -1} so the caller can skip the precheck comparison for that
     * response and fall back to the {@link org.apache.commons.io.input.BoundedInputStream} cap and
     * the authoritative post-copy length check to enforce the limit.
     * </p>
     *
     * @param value the raw {@code Content-Length} header value, may be {@code null}
     * @return the parsed non-negative content length, or {@code -1} if the value could not be parsed
     */
    protected static long parseDeclaredContentLength(final String value) {
        if (value == null) {
            return -1L;
        }
        try {
            final long parsed = Long.parseLong(value.trim());
            return parsed >= 0L ? parsed : -1L;
        } catch (final NumberFormatException e) {
            return -1L;
        }
    }

    /**
     * Reads the body of a robots.txt response, rejecting it once it exceeds {@code maxLength}.
     * A declared {@code Content-Length} over the limit is rejected before anything is read; a body
     * without it (chunked) is read only up to one byte over the limit. The stream is not closed:
     * closing an unfinished response stream would read the rest of it, so the caller aborts the
     * request when this method throws and releases the entity otherwise.
     *
     * @param robotsTxtUrl the robots.txt URL, for the message
     * @param contentLength the raw {@code Content-Length} header value, may be {@code null}
     * @param in the response body
     * @param maxLength the maximum length in bytes
     * @return the body
     * @throws IOException if the body cannot be read
     * @throws MaxLengthExceededException if the body is longer than {@code maxLength}
     */
    protected static byte[] readRobotsTxtBody(final String robotsTxtUrl, final String contentLength, final InputStream in,
            final long maxLength) throws IOException {
        final long declaredContentLength = parseDeclaredContentLength(contentLength);
        if (declaredContentLength > maxLength) {
            throw new MaxLengthExceededException(
                    "The content length (" + declaredContentLength + " byte) is over " + maxLength + " byte. The url is " + robotsTxtUrl);
        }
        if (in == null) {
            return new byte[0];
        }
        final byte[] body =
                BoundedInputStream.builder().setInputStream(in).setMaxCount(incrementWithoutOverflow(maxLength)).get().readAllBytes();
        if (body.length > maxLength) {
            throw new MaxLengthExceededException(
                    "The content length (" + body.length + " byte) is over " + maxLength + " byte. The url is " + robotsTxtUrl);
        }
        return body;
    }

    /**
     * Returns the charset parameter of a Content-Type header value.
     *
     * @param contentType the Content-Type header value, may be {@code null}
     * @return the charset, or {@code null} if there is none
     */
    protected static String getCharset(final String contentType) {
        if (contentType == null) {
            return null;
        }
        for (final String param : contentType.split(";")) {
            final String value = param.trim();
            if (value.regionMatches(true, 0, "charset=", 0, 8)) {
                final String charset = value.substring(8).trim().replace("\"", "");
                return charset.isEmpty() ? null : charset;
            }
        }
        return null;
    }

    /**
     * Returns the charset parameter of a Content-Type header value if the JVM supports it.
     * A name that is malformed or unknown is treated as no declaration at all: the transformers and
     * the extractors decode with whatever the response reports, and none of them could do so with it.
     *
     * @param contentType the Content-Type header value, may be {@code null}
     * @return the charset, or {@code null} if there is none or it is not supported
     */
    protected static String getSupportedCharset(final String contentType) {
        final String charset = getCharset(contentType);
        if (charset == null) {
            return null;
        }
        try {
            return Charset.isSupported(charset) ? charset : null;
        } catch (final IllegalCharsetNameException e) {
            return null;
        }
    }

    /**
     * Returns whether a host is to be connected to directly rather than through the proxy.
     * Matching follows the {@code http.nonProxyHosts} system property: case-insensitive, with a
     * leading or trailing {@code *} as a wildcard, and an IPv6 address may be written in brackets.
     *
     * @param host the host name or address of the target
     * @param nonProxyHosts the host patterns separated by {@code |}, may be {@code null}
     * @return true if the host matches one of the patterns
     */
    protected static boolean isNonProxyHost(final String host, final String nonProxyHosts) {
        if (host == null || nonProxyHosts == null) {
            return false;
        }
        final String target = host.toLowerCase(Locale.ROOT);
        for (final String value : nonProxyHosts.split("\\|")) {
            final String pattern = value.trim().toLowerCase(Locale.ROOT);
            if (pattern.isEmpty()) {
                continue;
            }
            if (matchesHostPattern(target, pattern) || target.indexOf(':') >= 0 && matchesHostPattern("[" + target + "]", pattern)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesHostPattern(final String host, final String pattern) {
        if (pattern.startsWith("*")) {
            return host.endsWith(pattern.substring(1));
        }
        if (pattern.endsWith("*")) {
            return host.startsWith(pattern.substring(0, pattern.length() - 1));
        }
        return host.equals(pattern);
    }

    /**
     * Returns the redirect location for a Location header. The fragment is removed, as it is for a link. A reference
     * without a scheme is resolved against the request URL (RFC 9110). An absolute URL is otherwise returned as it is,
     * without parsing it.
     *
     * @param url The request URL
     * @param location The location header value
     * @return The redirect location
     */
    protected static String resolveRedirectLocation(final String url, final String location) {
        final int fragment = location.indexOf('#');
        final String reference = fragment < 0 ? location : location.substring(0, fragment);
        if (SCHEME_PATTERN.matcher(reference).lookingAt()) {
            return reference;
        }
        return constructRedirectLocation(url, reference);
    }

    /**
     * Constructs the redirect location from a base URL and location header.
     *
     * @param url The base URL
     * @param location The location header value
     * @return The constructed redirect location
     */
    protected static String constructRedirectLocation(final String url, final String location) {
        try {
            URI uri = new URI(url);
            if (StringUtil.isNotEmpty(location)) {
                final String reference = location.replace(" ", "%20");
                if (reference.startsWith("?")) {
                    // URI#resolve would drop the last segment of the path
                    final int query = url.indexOf('?');
                    uri = new URI((query < 0 ? url : url.substring(0, query)) + reference);
                } else {
                    uri = uri.resolve(reference);
                }
            }
            return ABOVE_ROOT_PATTERN.matcher(uri.normalize().toASCIIString()).replaceFirst("$1/");
        } catch (final URISyntaxException e) {
            throw new CrawlingAccessException(e);
        }
    }
}
