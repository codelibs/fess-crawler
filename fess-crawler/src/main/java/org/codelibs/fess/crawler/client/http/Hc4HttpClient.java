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

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import javax.net.ssl.SSLContext;

import org.apache.commons.io.input.BoundedInputStream;
import org.apache.commons.io.output.DeferredFileOutputStream;
import org.apache.commons.lang3.SystemUtils;
import org.apache.http.Header;
import org.apache.http.HttpEntity;
import org.apache.http.HttpException;
import org.apache.http.HttpHost;
import org.apache.http.HttpRequest;
import org.apache.http.HttpResponse;
import org.apache.http.auth.AuthScheme;
import org.apache.http.auth.AuthSchemeProvider;
import org.apache.http.auth.AuthScope;
import org.apache.http.auth.Credentials;
import org.apache.http.client.AuthCache;
import org.apache.http.client.CookieStore;
import org.apache.http.client.CredentialsProvider;
import org.apache.http.client.config.CookieSpecs;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.client.methods.HttpHead;
import org.apache.http.client.methods.HttpUriRequest;
import org.apache.http.client.protocol.HttpClientContext;
import org.apache.http.client.utils.DateUtils;
import org.apache.http.config.Lookup;
import org.apache.http.config.Registry;
import org.apache.http.config.RegistryBuilder;
import org.apache.http.conn.DnsResolver;
import org.apache.http.conn.HttpClientConnectionManager;
import org.apache.http.conn.routing.HttpRoutePlanner;
import org.apache.http.conn.socket.ConnectionSocketFactory;
import org.apache.http.conn.socket.LayeredConnectionSocketFactory;
import org.apache.http.conn.socket.PlainConnectionSocketFactory;
import org.apache.http.conn.ssl.NoopHostnameVerifier;
import org.apache.http.conn.ssl.SSLConnectionSocketFactory;
import org.apache.http.conn.util.PublicSuffixMatcher;
import org.apache.http.conn.util.PublicSuffixMatcherLoader;
import org.apache.http.cookie.Cookie;
import org.apache.http.cookie.CookieSpecProvider;
import org.apache.http.impl.auth.BasicScheme;
import org.apache.http.impl.auth.NTLMScheme;
import org.codelibs.fess.crawler.client.http.ntlm.JcifsEngine;
import org.apache.http.impl.client.BasicAuthCache;
import org.apache.http.impl.client.BasicCookieStore;
import org.apache.http.impl.client.BasicCredentialsProvider;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClientBuilder;
import org.apache.http.impl.conn.DefaultProxyRoutePlanner;
import org.apache.http.impl.conn.PoolingHttpClientConnectionManager;
import org.apache.http.impl.cookie.DefaultCookieSpecProvider;
import org.apache.http.impl.cookie.DefaultCookieSpecProvider.CompatibilityLevel;
import org.apache.http.impl.cookie.IgnoreSpecProvider;
import org.apache.http.impl.cookie.NetscapeDraftSpecProvider;
import org.apache.http.impl.cookie.RFC6265CookieSpecProvider;
import org.apache.http.message.BasicHeader;
import org.apache.http.protocol.BasicHttpContext;
import org.apache.http.protocol.HttpContext;
import org.apache.http.ssl.SSLContextBuilder;
import org.apache.http.util.EntityUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.codelibs.core.beans.BeanDesc;
import org.codelibs.core.beans.PropertyDesc;
import org.codelibs.core.beans.factory.BeanDescFactory;
import org.codelibs.core.io.CloseableUtil;
import org.codelibs.core.io.CopyUtil;
import org.codelibs.core.lang.StringUtil;
import org.codelibs.core.misc.Pair;
import org.codelibs.core.timer.TimeoutManager;
import org.codelibs.core.timer.TimeoutTask;
import org.codelibs.fess.crawler.Constants;
import org.codelibs.fess.crawler.CrawlerContext;
import org.codelibs.fess.crawler.client.AccessTimeoutTarget;
import org.apache.http.auth.NTCredentials;
import org.apache.http.auth.UsernamePasswordCredentials;
import org.codelibs.fess.crawler.client.http.config.CredentialsConfig;
import org.codelibs.fess.crawler.client.http.config.WebAuthenticationConfig;
import org.codelibs.fess.crawler.client.http.conn.IdnDnsResolver;
import org.codelibs.fess.crawler.client.http.form.Hc4FormScheme;
import org.codelibs.fess.crawler.entity.RequestData;
import org.codelibs.fess.crawler.entity.ResponseData;
import org.codelibs.fess.crawler.exception.CrawlerSystemException;
import org.codelibs.fess.crawler.exception.CrawlingAccessException;
import org.codelibs.fess.crawler.exception.MaxLengthExceededException;
import org.codelibs.fess.crawler.exception.RobotsTxtDisallowedException;
import org.codelibs.fess.crawler.exception.RobotsTxtUnavailableException;
import org.codelibs.fess.crawler.exception.RobotsTxtVisitTimeException;
import org.codelibs.fess.crawler.helper.ContentLengthHelper;
import org.codelibs.fess.crawler.helper.MimeTypeHelper;
import org.codelibs.fess.crawler.helper.RobotsTxtFetcher;
import org.codelibs.fess.crawler.helper.RobotsTxtHelper;
import org.codelibs.fess.crawler.helper.RobotsTxtPolicy;
import org.codelibs.fess.crawler.helper.RobotsTxtResponse;
import org.codelibs.fess.crawler.util.CrawlingParameterUtil;
import org.codelibs.fess.crawler.util.UserInfoUtil;

import jakarta.annotation.Resource;

/**
 * Hc4HttpClient is an HTTP client implementation using Apache HttpComponents 4.x.
 * It extends {@link HcHttpClient} and provides various configurations and settings
 * for making HTTP requests, including connection timeouts, proxy settings, user agent,
 * request headers, cookie management, and SSL configurations. The client also supports
 * robots.txt parsing and form-based authentication schemes.
 *
 * @see HcHttpClient
 */
public class Hc4HttpClient extends HcHttpClient {

    /** Logger instance for this class */
    private static final Logger logger = LogManager.getLogger(Hc4HttpClient.class);

    /**
     * Constructs a new Hc4HttpClient.
     */
    public Hc4HttpClient() {
        // Default constructor
    }

    /** Helper for processing robots.txt files */
    @Resource
    protected RobotsTxtHelper robotsTxtHelper;

    /** Helper for managing content length limits */
    @Resource
    protected ContentLengthHelper contentLengthHelper;

    /** Helper for determining MIME types */
    @Resource
    protected MimeTypeHelper mimeTypeHelper;

    /** The HTTP client instance */
    protected volatile CloseableHttpClient httpClient;

    /** List of request headers to be sent with each request */
    private final List<Header> requestHeaderList = new ArrayList<>();

    /** Map of HTTP client properties */
    private final Map<String, Object> httpClientPropertyMap = new HashMap<>();

    /** Task for monitoring idle connections */
    private TimeoutTask connectionMonitorTask;

    /** Connection timeout in milliseconds */
    protected Integer connectionTimeout;

    /** Maximum total number of connections */
    protected Integer maxTotalConnections;

    /** Maximum connections per route */
    protected Integer maxConnectionsPerRoute;

    /** Socket timeout in milliseconds */
    protected Integer soTimeout;

    /** Cookie specification to use */
    protected String cookieSpec;

    /** User agent string */
    protected String userAgent = "Crawler";

    /** HTTP client context for requests */
    protected HttpClientContext httpClientContext = HttpClientContext.create();

    /** Proxy host name */
    protected String proxyHost;

    /** Proxy port number */
    protected Integer proxyPort;

    /** Proxy authentication scheme */
    protected AuthScheme proxyAuthScheme = new BasicScheme();

    /** Proxy credentials */
    protected Credentials proxyCredentials;

    /** Default MIME type for unknown content */
    protected String defaultMimeType = APPLICATION_OCTET_STREAM;

    /** Cookie store for managing cookies */
    protected CookieStore cookieStore = new BasicCookieStore();

    /** HTTP client connection manager */
    protected HttpClientConnectionManager clientConnectionManager;

    /** DNS resolver for hostname resolution */
    protected DnsResolver dnsResolver = new IdnDnsResolver();

    /** Map of authentication scheme providers */
    protected Map<String, AuthSchemeProvider> authSchemeProviderMap;

    /** Connection check interval in seconds */
    protected int connectionCheckInterval = 5; // sec

    /** Idle connection timeout in milliseconds */
    protected long idleConnectionTimeout = 60 * 1000L; // 1min

    /** Pattern for matching HTTP redirect status codes */
    protected Pattern redirectHttpStatusPattern = Pattern.compile("[3][0-9][0-9]");

    /** Whether to use robots.txt disallow rules */
    protected boolean useRobotsTxtDisallows = true;

    /** Whether to use robots.txt allow rules */
    protected boolean useRobotsTxtAllows = true;

    /** Whether an unavailable robots.txt (429, 5xx or a network error) allows every URL of the site */
    protected boolean robotsTxtAllowOnUnavailable = false;

    /** Retries after the first failed robots.txt fetch before the site is given up, or null for the crawler context value */
    protected Integer robotsTxtMaxRetries;

    /** The request configuration for robots.txt: the default one with redirects disabled */
    protected RequestConfig robotsTxtRequestConfig;

    /** Credentials provider for authentication */
    protected CredentialsProvider credentialsProvider = new BasicCredentialsProvider();

    /** Authentication cache */
    protected AuthCache authCache = new BasicAuthCache();

    /** HTTP route planner */
    protected HttpRoutePlanner routePlanner;

    /** Whether HTTP redirects are enabled */
    protected boolean redirectsEnabled = false;

    /** Cookie specification registry */
    protected Lookup<CookieSpecProvider> cookieSpecRegistry;

    /** Cookie date patterns for parsing */
    protected String[] cookieDatePatterns = { //
            DateUtils.PATTERN_RFC1123, //
            DateUtils.PATTERN_RFC1036, //
            DateUtils.PATTERN_ASCTIME, //
            StringUtil.EMPTY//
    };

    /** SSL socket factory for HTTPS connections */
    protected LayeredConnectionSocketFactory sslSocketFactory;

    /**
    * Initializes the HTTP client with the necessary configurations and settings.
    * This method sets up the request configurations, authentication schemes,
    * user agent, proxy settings, request headers, cookie store, and connection manager.
    * It also processes form-based authentication schemes and sets up the HTTP client context.
    */
    @Override
    public synchronized void init() {
        if (httpClient != null) {
            return;
        }

        if (logger.isDebugEnabled()) {
            logger.debug("Initializing {}", Hc4HttpClient.class.getName());
        }

        super.init();

        // robots.txt parser
        final Boolean robotsTxtEnabled = getInitParameter(ROBOTS_TXT_ENABLED_PROPERTY, Boolean.TRUE, Boolean.class);
        if (robotsTxtHelper != null) {
            robotsTxtHelper.setEnabled(robotsTxtEnabled);
        }
        robotsTxtAllowOnUnavailable =
                getInitParameter(ROBOTS_TXT_ALLOW_ON_UNAVAILABLE_PROPERTY, robotsTxtAllowOnUnavailable, Boolean.class);
        robotsTxtMaxRetries = getInitParameter(ROBOTS_TXT_MAX_RETRIES_PROPERTY, robotsTxtMaxRetries, Integer.class);

        // httpclient
        final RequestConfig.Builder requestConfigBuilder = RequestConfig.custom();
        final HttpClientBuilder httpClientBuilder = HttpClientBuilder.create();

        final Integer connectionTimeoutParam = getInitParameter(CONNECTION_TIMEOUT_PROPERTY, connectionTimeout, Integer.class);
        if (connectionTimeoutParam != null) {
            requestConfigBuilder.setConnectTimeout(connectionTimeoutParam);

        }
        final Integer soTimeoutParam = getInitParameter(SO_TIMEOUT_PROPERTY, soTimeout, Integer.class);
        if (soTimeoutParam != null) {
            requestConfigBuilder.setSocketTimeout(soTimeoutParam);
        }

        // AuthSchemeFactory
        final RegistryBuilder<AuthSchemeProvider> authSchemeProviderBuilder = RegistryBuilder.create();
        @SuppressWarnings("unchecked")
        final Map<String, AuthSchemeProvider> factoryMap =
                getInitParameter(AUTH_SCHEME_PROVIDERS_PROPERTY, authSchemeProviderMap, Map.class);
        if (factoryMap != null) {
            for (final Map.Entry<String, AuthSchemeProvider> entry : factoryMap.entrySet()) {
                authSchemeProviderBuilder.register(entry.getKey(), entry.getValue());
            }
        }

        // user agent
        userAgent = getInitParameter(USER_AGENT_PROPERTY, userAgent, String.class);
        if (StringUtil.isNotBlank(userAgent)) {
            httpClientBuilder.setUserAgent(userAgent);
        }

        final HttpRoutePlanner planner = buildRoutePlanner();
        if (planner != null) {
            httpClientBuilder.setRoutePlanner(planner);
        }

        // Authentication
        final Hc4Authentication[] siteCredentialList = getAuthenticationArray();
        final List<Pair<Hc4FormScheme, Credentials>> formSchemeList = new ArrayList<>();
        for (final Hc4Authentication authentication : siteCredentialList) {
            final AuthScheme authScheme = authentication.getAuthScheme();
            if (authScheme instanceof Hc4FormScheme) {
                formSchemeList.add(new Pair<>((Hc4FormScheme) authScheme, authentication.getCredentials()));
            } else {
                final AuthScope authScope = authentication.getAuthScope();
                credentialsProvider.setCredentials(authScope, authentication.getCredentials());
                if (authScope.getHost() != null && authScheme != null) {
                    final HttpHost targetHost = new HttpHost(authScope.getHost(), authScope.getPort());
                    authCache.put(targetHost, authScheme);
                }
            }
        }

        httpClientContext.setAuthCache(authCache);
        httpClientContext.setCredentialsProvider(credentialsProvider);

        // Request Header
        final RequestHeader[] requestHeaders = getInitParameter(REQUEST_HEADERS_PROPERTY, new RequestHeader[0], RequestHeader[].class);
        for (final RequestHeader requestHeader : requestHeaders) {
            if (requestHeader.isValid()) {
                requestHeaderList.add(new BasicHeader(requestHeader.getName(), requestHeader.getValue()));
            }
        }

        // do not redirect
        requestConfigBuilder.setRedirectsEnabled(getInitParameter(REDIRECTS_ENABLED, redirectsEnabled, Boolean.class));

        // cookie
        if (cookieSpec != null) {
            requestConfigBuilder.setCookieSpec(cookieSpec);
        }

        // cookie store
        httpClientBuilder.setDefaultCookieStore(cookieStore);
        if (cookieStore != null) {
            final Cookie[] cookies = getInitParameter(COOKIES_PROPERTY, new Cookie[0], Cookie[].class);
            for (final Cookie cookie : cookies) {
                cookieStore.addCookie(cookie);
            }
        }

        // cookie registry
        final Lookup<CookieSpecProvider> cookieSpecRegistry = buildCookieSpecRegistry();
        if (cookieSpecRegistry != null) {
            httpClientBuilder.setDefaultCookieSpecRegistry(cookieSpecRegistry);
        }

        clientConnectionManager = buildConnectionManager(httpClientBuilder);

        connectionMonitorTask = TimeoutManager.getInstance()
                .addTimeoutTarget(new Hc4ConnectionMonitorTarget(clientConnectionManager, idleConnectionTimeout), connectionCheckInterval,
                        true);

        final RequestConfig requestConfig = requestConfigBuilder.build();
        // robots.txt redirects are followed by RobotsTxtHelper, which counts them
        robotsTxtRequestConfig = RequestConfig.copy(requestConfig).setRedirectsEnabled(false).build();

        final CloseableHttpClient closeableHttpClient = httpClientBuilder.setDnsResolver(dnsResolver)
                .setConnectionManager(clientConnectionManager)
                .setDefaultRequestConfig(requestConfig)
                .build();
        if (!httpClientPropertyMap.isEmpty()) {
            final BeanDesc beanDesc = BeanDescFactory.getBeanDesc(closeableHttpClient.getClass());
            for (final Map.Entry<String, Object> entry : httpClientPropertyMap.entrySet()) {
                final String propertyName = entry.getKey();
                if (beanDesc.hasPropertyDesc(propertyName)) {
                    final PropertyDesc propertyDesc = beanDesc.getPropertyDesc(propertyName);
                    propertyDesc.setValue(closeableHttpClient, entry.getValue());
                } else {
                    logger.warn("Property not found in HTTP client: propertyName={}, clientClass={}", propertyName,
                            closeableHttpClient.getClass().getName());
                }
            }
        }

        formSchemeList.forEach(p -> {
            final Hc4FormScheme scheme = p.getFirst();
            final Credentials credentials = p.getSecond();
            scheme.authenticate(credentials, (request, consumer) -> {

                // request header
                for (final Header header : requestHeaderList) {
                    request.addHeader(header);
                }

                HttpEntity httpEntity = null;
                try {
                    final HttpResponse response = closeableHttpClient.execute(request, new BasicHttpContext(httpClientContext));
                    httpEntity = response.getEntity();
                    consumer.accept(response, httpEntity);
                } catch (final Exception e) {
                    request.abort();
                    logger.warn("Failed to authenticate with form-based authentication: scheme={}, url={}", scheme, request.getURI(), e);
                } finally {
                    EntityUtils.consumeQuietly(httpEntity);
                }
            });
        });

        httpClient = closeableHttpClient;
        if (logger.isInfoEnabled()) {
            logger.info("HTTP client initialized successfully: userAgent={}, maxTotal={}, defaultMaxPerRoute={}", userAgent,
                    maxTotalConnections, maxConnectionsPerRoute);
        }
    }

    /**
     * Builds the HTTP client connection manager with SSL and connection pool settings.
     *
     * @param httpClientBuilder The HTTP client builder
     * @return The configured connection manager
     */
    protected HttpClientConnectionManager buildConnectionManager(final HttpClientBuilder httpClientBuilder) {
        // SSL
        final LayeredConnectionSocketFactory sslSocketFactory = buildSSLSocketFactory(httpClientBuilder);
        final Registry<ConnectionSocketFactory> socketFactoryRegistry = RegistryBuilder.<ConnectionSocketFactory> create()//
                .register("http", PlainConnectionSocketFactory.getSocketFactory())//
                .register("https", sslSocketFactory)
                .build();

        final long timeToLive = getInitParameter(TIME_TO_LIVE_PROPERTY, 5L, Long.class);
        final TimeUnit timeUnit = TimeUnit.valueOf(getInitParameter(TIME_TO_LIVE_TIME_UNIT_PROPERTY, "MINUTES", String.class));
        final int maxTotal = getInitParameter(MAX_TOTAL_CONNECTION_PROPERTY, 200, Integer.class);
        final int defaultMaxPerRoute = getInitParameter(DEFAULT_MAX_CONNECTION_PER_ROUTE_PROPERTY, 20, Integer.class);

        final PoolingHttpClientConnectionManager connectionManager =
                new PoolingHttpClientConnectionManager(socketFactoryRegistry, null, null, dnsResolver, timeToLive, timeUnit);
        connectionManager.setMaxTotal(maxTotal);
        connectionManager.setDefaultMaxPerRoute(defaultMaxPerRoute);
        return connectionManager;
    }

    /**
     * Builds the SSL socket factory for HTTPS connections.
     *
     * @param httpClientBuilder The HTTP client builder
     * @return The configured SSL socket factory
     */
    protected LayeredConnectionSocketFactory buildSSLSocketFactory(final HttpClientBuilder httpClientBuilder) {
        if (sslSocketFactory != null) {
            return sslSocketFactory;
        }
        if (getInitParameter(IGNORE_SSL_CERTIFICATE_PROPERTY, false, Boolean.class)) {
            try {
                final SSLContext sslContext = new SSLContextBuilder().loadTrustMaterial(null, (arg0, arg1) -> true).build();
                httpClientBuilder.setSSLContext(sslContext);
                logger.warn(
                        "SSL certificate validation is disabled. This configuration is insecure and should only be used in development/testing environments.");
                return new SSLConnectionSocketFactory(sslContext, NoopHostnameVerifier.INSTANCE);
            } catch (final Exception e) {
                logger.warn("Failed to create SSL context with trust-all strategy: property={}", IGNORE_SSL_CERTIFICATE_PROPERTY, e);
            }
        }
        return SSLConnectionSocketFactory.getSocketFactory();
    }

    /**
     * Builds the cookie specification registry.
     *
     * @return The configured cookie specification registry
     */
    protected Lookup<CookieSpecProvider> buildCookieSpecRegistry() {
        if (cookieSpecRegistry != null) {
            return cookieSpecRegistry;
        }

        final PublicSuffixMatcher publicSuffixMatcher = PublicSuffixMatcherLoader.getDefault();
        final CookieSpecProvider defaultProvider =
                new DefaultCookieSpecProvider(CompatibilityLevel.DEFAULT, publicSuffixMatcher, cookieDatePatterns, false);
        final CookieSpecProvider laxStandardProvider =
                new RFC6265CookieSpecProvider(RFC6265CookieSpecProvider.CompatibilityLevel.RELAXED, publicSuffixMatcher);
        final CookieSpecProvider strictStandardProvider =
                new RFC6265CookieSpecProvider(RFC6265CookieSpecProvider.CompatibilityLevel.STRICT, publicSuffixMatcher);
        return RegistryBuilder.<CookieSpecProvider> create()//
                .register(CookieSpecs.DEFAULT, defaultProvider)//
                .register("best-match", defaultProvider)//
                .register("compatibility", defaultProvider)//
                .register(CookieSpecs.STANDARD, laxStandardProvider)//
                .register(CookieSpecs.STANDARD_STRICT, strictStandardProvider)//
                .register(CookieSpecs.NETSCAPE, new NetscapeDraftSpecProvider())//
                .register(CookieSpecs.IGNORE_COOKIES, new IgnoreSpecProvider())//
                .build();
    }

    @Override
    public void close() {
        if (httpClient == null) {
            return;
        }
        if (logger.isDebugEnabled()) {
            logger.debug("Closing HTTP client...");
        }
        if (connectionMonitorTask != null) {
            connectionMonitorTask.cancel();
            if (logger.isDebugEnabled()) {
                logger.debug("Connection monitor task cancelled");
            }
        }
        if (httpClient != null) {
            try {
                httpClient.close();
                if (logger.isDebugEnabled()) {
                    logger.debug("HTTP client closed successfully");
                }
            } catch (final IOException e) {
                logger.warn("Failed to close HTTP client", e);
            }
            httpClient = null;
            if (clientConnectionManager != null) {
                clientConnectionManager.shutdown();
                if (logger.isDebugEnabled()) {
                    logger.debug("HTTP client connection manager shutdown complete");
                }
            }
        }
    }

    /**
     * Adds a property to the HTTP client configuration.
     *
     * @param name The property name
     * @param value The property value
     */
    public void addHttpClientProperty(final String name, final Object value) {
        if (StringUtil.isNotBlank(name) && value != null) {
            httpClientPropertyMap.put(name, value);
        }
    }

    /**
     * Checks the given URL against the robots.txt of its origin.
     * robots.txt is fetched once per origin through {@link #fetchRobotsTxt(String)} and resolved by
     * {@link RobotsTxtHelper#checkRobotsTxt(CrawlerContext, String, String, RobotsTxtFetcher, RobotsTxtPolicy)};
     * nothing is done without a crawler context for the current thread.
     *
     * @param url The URL to check
     * @throws RobotsTxtDisallowedException if robots.txt does not allow the URL
     * @throws RobotsTxtVisitTimeException if the Visit-time of robots.txt does not allow a visit now
     * @throws RobotsTxtUnavailableException if robots.txt is unavailable and the URL should be retried later
     */
    protected void processRobotsTxt(final String url) {
        if (StringUtil.isBlank(url)) {
            throw new CrawlerSystemException("HTTP URL is null or empty. Cannot process robots.txt without a valid URL.");
        }

        if (robotsTxtHelper == null || !robotsTxtHelper.isEnabled()) {
            // not support robots.txt
            return;
        }

        // crawler context
        final CrawlerContext crawlerContext = CrawlingParameterUtil.getCrawlerContext();
        if (crawlerContext == null) {
            // wrong state
            return;
        }

        final RobotsTxtPolicy policy = new RobotsTxtPolicy(useRobotsTxtAllows, useRobotsTxtDisallows, robotsTxtAllowOnUnavailable,
                robotsTxtMaxRetries != null ? robotsTxtMaxRetries : crawlerContext.getRobotsTxtMaxRetries());
        robotsTxtHelper.checkRobotsTxt(crawlerContext, url, userAgent, this::fetchRobotsTxt, policy);
    }

    /**
     * Fetches a robots.txt URL once with the request headers of this client, without following redirects.
     * The body of a 2xx response is read up to the maximum length for {@code text/plain}.
     *
     * @param robotsTxtUrl The robots.txt URL
     * @return The response
     * @throws IOException If the request fails
     * @throws MaxLengthExceededException If the body is too large
     */
    protected RobotsTxtResponse fetchRobotsTxt(final String robotsTxtUrl) throws IOException {
        final HttpGet httpGet = new HttpGet(robotsTxtUrl);
        for (final Header header : requestHeaderList) {
            httpGet.addHeader(header);
        }
        httpGet.setConfig(robotsTxtRequestConfig);

        HttpEntity httpEntity = null;
        try {
            final HttpResponse response = executeHttpClient(httpGet);
            httpEntity = response.getEntity();
            final int statusCode = response.getStatusLine().getStatusCode();
            byte[] body = null;
            String charset = null;
            if (statusCode >= 200 && statusCode < 300 && httpEntity != null) {
                final long maxLength = contentLengthHelper != null ? contentLengthHelper.getMaxLength("text/plain") : Long.MAX_VALUE;
                body = readRobotsTxtBody(robotsTxtUrl, getHeaderValue(response, "Content-Length"), httpEntity.getContent(), maxLength);
                charset = getCharset(getHeaderValue(response, "Content-Type"));
            }
            return new RobotsTxtResponse(statusCode, getHeaderValue(response, "Location"), getHeaderValue(response, "Retry-After"), body,
                    charset);
        } catch (final IOException | RuntimeException e) {
            httpGet.abort();
            throw e;
        } finally {
            EntityUtils.consumeQuietly(httpEntity);
        }
    }

    private static String getHeaderValue(final HttpResponse response, final String name) {
        final Header header = response.getFirstHeader(name);
        return header != null ? header.getValue() : null;
    }

    /**
     * Converts a robots.txt pattern to a regular expression.
     *
     * @param path The robots.txt pattern to convert
     * @return The equivalent regular expression
     * @deprecated robots.txt rules are no longer converted into URL filter patterns; they are matched by
     *             {@link RobotsTxtHelper#checkRobotsTxt(CrawlerContext, String, String, RobotsTxtFetcher, RobotsTxtPolicy)}.
     */
    @Deprecated
    protected String convertRobotsTxtPatternToRegex(final String path) {
        String newPath = path.replace(".", "\\.").replace("?", "\\?").replace("*", ".*");
        if (newPath.charAt(0) != '/') {
            newPath = ".*" + newPath;
        }
        if (!newPath.endsWith("$") && !newPath.endsWith(".*")) {
            newPath = newPath + ".*";
        }
        return newPath.replace(".*.*", ".*");
    }

    /*
     * (non-Javadoc)
     *
     * @see org.codelibs.fess.crawler.http.HttpClient#doGet(java.lang.String)
     */
    @Override
    public ResponseData doGet(final String url) {
        return doHttpMethod(url, createHttpGet(url));
    }

    /**
     * Performs a GET request with the headers of the request data.
     * Crawler GETs made through {@code execute} go through this method, so a subclass that customizes GET
     * should override this method (or {@code doHttpMethod}) rather than {@code doGet(String)}.
     * The per-request headers are sent in addition to the client-wide request headers.
     *
     * @param request The request data
     * @return The response data
     */
    @Override
    public ResponseData doGet(final RequestData request) {
        final String url = request.getUrl();
        final HttpUriRequest httpGet = createHttpGet(url);
        request.getHeaders().forEach(httpGet::setHeader);
        return doHttpMethod(url, httpGet);
    }

    private HttpUriRequest createHttpGet(final String url) {
        try {
            return new HttpGet(url);
        } catch (final IllegalArgumentException e) {
            throw new CrawlingAccessException("The url may not be valid: " + UserInfoUtil.removeUserInfo(url), e);
        }
    }

    /*
     * (non-Javadoc)
     *
     * @see org.codelibs.fess.crawler.http.HttpClient#doHead(java.lang.String)
     */
    @Override
    public ResponseData doHead(final String url) {
        HttpUriRequest httpHead;
        try {
            httpHead = new HttpHead(url);
        } catch (final IllegalArgumentException e) {
            throw new CrawlingAccessException("The url may not be valid: " + UserInfoUtil.removeUserInfo(url), e);
        }
        return doHttpMethod(url, httpHead);
    }

    /**
     * Executes an HTTP method for the given URL and request.
     *
     * @param url The URL to access
     * @param httpRequest The HTTP request to execute
     * @return The response data
     */
    public ResponseData doHttpMethod(final String url, final HttpUriRequest httpRequest) {
        if (httpClient == null) {
            init();
        }

        if (logger.isDebugEnabled()) {
            logger.debug("Accessing {}", UserInfoUtil.removeUserInfo(url));
        }

        // start
        AccessTimeoutTarget accessTimeoutTarget = null;
        TimeoutTask accessTimeoutTask = null;
        if (accessTimeout != null) {
            accessTimeoutTarget = new AccessTimeoutTarget(Thread.currentThread());
            accessTimeoutTask = TimeoutManager.getInstance().addTimeoutTarget(accessTimeoutTarget, accessTimeout, false);
        }

        try {
            return processHttpMethod(url, httpRequest);
        } finally {
            if (accessTimeoutTarget != null) {
                accessTimeoutTarget.stop();
                if (!accessTimeoutTask.isCanceled()) {
                    accessTimeoutTask.cancel();
                }
            }
        }
    }

    /**
     * Processes an HTTP method request and returns the response data.
     * This method handles the complete HTTP request lifecycle including content processing,
     * redirect handling, and error management.
     *
     * @param url The URL being accessed
     * @param httpRequest The HTTP request to process
     * @return The response data containing the retrieved information
     */
    protected ResponseData processHttpMethod(final String url, final HttpUriRequest httpRequest) {
        try {
            processRobotsTxt(url);
        } catch (final RobotsTxtDisallowedException | RobotsTxtVisitTimeException | RobotsTxtUnavailableException e) {
            throw e;
        } catch (final CrawlingAccessException e) {
            if (logger.isInfoEnabled()) {
                final StringBuilder buf = new StringBuilder(100);
                buf.append(e.getMessage());
                if (e.getCause() != null) {
                    buf.append(e.getCause().getMessage());
                }
                logger.info(buf.toString());
            } else if (logger.isDebugEnabled()) {
                logger.debug("Crawling Access Exception at {}", UserInfoUtil.removeUserInfo(url), e);
            }
        }

        // request header
        for (final Header header : requestHeaderList) {
            httpRequest.addHeader(header);
        }

        ResponseData responseData = new ResponseData();
        HttpEntity httpEntity = null;
        try {
            // get a content
            final HttpResponse response = executeHttpClient(httpRequest);
            httpEntity = response.getEntity();

            final int httpStatusCode = response.getStatusLine().getStatusCode();
            // redirect (304 Not Modified is a response without a body, not a redirect)
            if (httpStatusCode != Constants.NOT_MODIFIED_STATUS_CODE && isRedirectHttpStatus(httpStatusCode)) {
                final Header locationHeader = response.getFirstHeader("location");
                if (locationHeader != null) {
                    responseData.setRedirectLocation(resolveRedirectLocation(url, locationHeader.getValue()));
                    return responseData;
                }
                throw new CrawlingAccessException("Invalid redirect location at " + UserInfoUtil.removeUserInfo(url));
            }

            String contentType = null;
            String charset = Constants.UTF_8;
            final Header contentTypeHeader = response.getFirstHeader("Content-Type");
            if (contentTypeHeader != null) {
                contentType = contentTypeHeader.getValue();
                final String declaredCharset = getSupportedCharset(contentType);
                if (declaredCharset != null) {
                    charset = declaredCharset;
                }
                final int idx = contentType.indexOf(';');
                if (idx > 0) {
                    contentType = contentType.substring(0, idx);
                    if (APPLICATION_OCTET_STREAM.equals(contentType)) {
                        contentType = null;
                    }
                }
            }

            long contentLength = 0;
            if (httpEntity == null) {
                responseData.setResponseBody(new byte[0]);
                if (contentType == null) {
                    contentType = defaultMimeType;
                }
            } else {
                // Determine the effective max content length before downloading the body so an
                // oversized response can be rejected without fully buffering it in memory or on
                // disk. ContentLengthHelper#getMaxLength() never signals "no limit" via <= 0 --
                // addMaxLength()/setDefaultMaxLength() both reject negative values -- so, by the
                // convention used elsewhere in this codebase (see AbstractXmlExtractor#maxTextLength,
                // ApiExtractor#maxResponseSize), Long.MAX_VALUE is the "effectively unlimited" value.
                // contentLengthHelper itself may also be null (not injected, e.g. in some unit
                // tests), which likewise means no length bound applies here. When contentType is
                // still unknown at this point (no Content-Type header), the actual MIME type can
                // only be determined by sniffing the body after it has been downloaded, so the
                // per-type limit that will ultimately apply is not knowable yet either. Using just
                // the default max here would risk bounding -- and thus truncating -- the stream
                // below a larger per-type limit before the post-copy check ever runs; that check
                // only compares the length already read against the limit, it cannot recover bytes
                // the bound has already discarded. To stay safe, the overall upper bound across the
                // default and all per-type limits (ContentLengthHelper#getMaxLength()) is used
                // instead in that case. The post-copy check below still re-evaluates against the
                // (possibly sniffed) final contentType for the authoritative, exact comparison.
                final long maxLength;
                if (contentLengthHelper == null) {
                    maxLength = Long.MAX_VALUE;
                } else if (contentType == null) {
                    maxLength = contentLengthHelper.getMaxLength();
                } else {
                    maxLength = contentLengthHelper.getMaxLength(contentType);
                }
                final boolean lengthLimited = maxLength < Long.MAX_VALUE;

                // Content-Length precheck: reject an oversized response before downloading
                // anything, mirroring the robots.txt Content-Length check in
                // HcHttpClient#readRobotsTxtBody. A malformed or unparseable declared length
                // (e.g. "Content-Length: abc") must not fail the URL --
                // it is treated as unknown so this precheck is skipped for that response, relying on
                // the BoundedInputStream cap and the authoritative post-copy check below instead.
                long overDeclaredLength = -1;
                if (lengthLimited) {
                    final Header declaredContentLengthHeader = response.getFirstHeader("Content-Length");
                    if (declaredContentLengthHeader != null) {
                        final long declaredContentLength = parseDeclaredContentLength(declaredContentLengthHeader.getValue());
                        if (declaredContentLength >= 0 && declaredContentLength > maxLength) {
                            if (!skipContentOverMaxLength) {
                                throw createMaxLengthExceededException(declaredContentLength, maxLength, UserInfoUtil.removeUserInfo(url));
                            }
                            overDeclaredLength = declaredContentLength;
                        }
                    }
                }

                if (overDeclaredLength >= 0) {
                    // the body is not read: the connection is given up so that it is not drained either
                    httpRequest.abort();
                    responseData.setOverMaxContentLength(true);
                    responseData.setResponseBody(new byte[0]);
                    contentLength = overDeclaredLength;
                    if (contentType == null) {
                        contentType = mimeTypeHelper.getContentType(null, url);
                    }
                } else {
                    final InputStream entityStream = httpEntity.getContent();
                    // Bound the stream so a chunked/unknown-length body that turns out to be oversized
                    // is capped mid-copy instead of being fully buffered before the size check below
                    // runs. The +1 (via incrementWithoutOverflow) lets one extra byte through so the
                    // post-copy check can still detect and report the excess; when unlimited, the
                    // stream is used as-is so no cap is ever applied.
                    try (final InputStream responseBodyStream =
                            lengthLimited
                                    ? BoundedInputStream.builder()
                                            .setInputStream(entityStream)
                                            .setMaxCount(incrementWithoutOverflow(maxLength))
                                            .get()
                                    : entityStream;
                            final DeferredFileOutputStream dfos = DeferredFileOutputStream.builder()
                                    .setThreshold((int) maxCachedContentSize)
                                    .setPrefix("crawler-Hc4HttpClient-")
                                    .setSuffix(".out")
                                    .setDirectory(SystemUtils.getJavaIoTmpDir())
                                    .get()) {
                        CopyUtil.copy(responseBodyStream, dfos);
                        dfos.flush();

                        if (dfos.isInMemory()) {
                            responseData.setResponseBody(dfos.getData());
                            contentLength = dfos.getData().length;
                            if (contentType == null) {
                                try (InputStream is = new ByteArrayInputStream(dfos.getData())) {
                                    contentType = mimeTypeHelper.getContentType(is, url);
                                } catch (final Exception e) {
                                    if (logger.isDebugEnabled()) {
                                        logger.debug("Failed to detect MIME type, using default: url={}, defaultMimeType={}",
                                                UserInfoUtil.removeUserInfo(url), defaultMimeType, e);
                                    }
                                    contentType = defaultMimeType;
                                }
                            }
                        } else {
                            final File outputFile = dfos.getFile();
                            responseData.setResponseBody(outputFile, true);
                            contentLength = outputFile.length();
                            if (contentType == null) {
                                try (InputStream is = new FileInputStream(outputFile)) {
                                    contentType = mimeTypeHelper.getContentType(is, url);
                                } catch (final Exception e) {
                                    if (logger.isDebugEnabled()) {
                                        logger.debug(
                                                "Failed to detect MIME type from file, using default: url={}, file={}, defaultMimeType={}",
                                                url, outputFile.getAbsolutePath(), defaultMimeType, e);
                                    }
                                    contentType = defaultMimeType;
                                }
                            }
                        }
                    }
                }
            }

            // check file size
            if (contentLengthHelper != null) {
                final long maxLength = contentLengthHelper.getMaxLength(contentType);
                if (contentLength > maxLength) {
                    if (!skipContentOverMaxLength) {
                        throw createMaxLengthExceededException(contentLength, maxLength, UserInfoUtil.removeUserInfo(url));
                    }
                    responseData.setOverMaxContentLength(true);
                }
            }

            responseData.setUrl(url);
            responseData.setCharSet(charset);
            if (httpRequest instanceof HttpHead) {
                responseData.setMethod(Constants.HEAD_METHOD);
            } else {
                responseData.setMethod(Constants.GET_METHOD);
            }
            responseData.setHttpStatusCode(httpStatusCode);
            for (final Header header : response.getAllHeaders()) {
                responseData.addMetaData(header.getName(), header.getValue());
                responseData.addHeader(header.getName(), header.getValue());
            }
            final Header contentDispositionHeader = response.getFirstHeader("Content-Disposition");
            responseData.setFileName(getHttpFileName(contentDispositionHeader != null ? contentDispositionHeader.getValue() : null, url));
            responseData.setMimeType(contentType);
            final Header contentLengthHeader = response.getFirstHeader("Content-Length");
            // a 304 may declare the length of the unchanged representation, but it carries no body
            if (contentLengthHeader == null || httpStatusCode == Constants.NOT_MODIFIED_STATUS_CODE) {
                responseData.setContentLength(contentLength);
            } else {
                final String value = contentLengthHeader.getValue();
                try {
                    responseData.setContentLength(Long.parseLong(value));
                } catch (final Exception e) {
                    responseData.setContentLength(contentLength);
                }
            }
            checkMaxContentLength(responseData);
            if (responseData.isOverMaxContentLength()) {
                responseData.setResponseBody(new byte[0]);
            }
            final Header lastModifiedHeader = response.getFirstHeader("Last-Modified");
            if (lastModifiedHeader != null) {
                final String value = lastModifiedHeader.getValue();
                if (StringUtil.isNotBlank(value)) {
                    final Date d = parseLastModifiedDate(value);
                    if (d != null) {
                        responseData.setLastModified(d);
                    }
                }
            }

            return responseData;
        } catch (final UnknownHostException e) {
            closeResources(httpRequest, responseData);
            throw new CrawlingAccessException("Unknown host(" + e.getMessage() + "): " + UserInfoUtil.removeUserInfo(url), e);
        } catch (final NoRouteToHostException e) {
            closeResources(httpRequest, responseData);
            throw new CrawlingAccessException("No route to host(" + e.getMessage() + "): " + UserInfoUtil.removeUserInfo(url), e);
        } catch (final ConnectException e) {
            closeResources(httpRequest, responseData);
            throw new CrawlingAccessException("Connection time out(" + e.getMessage() + "): " + UserInfoUtil.removeUserInfo(url), e);
        } catch (final SocketException e) {
            closeResources(httpRequest, responseData);
            throw new CrawlingAccessException("Socket exception(" + e.getMessage() + "): " + UserInfoUtil.removeUserInfo(url), e);
        } catch (final IOException e) {
            closeResources(httpRequest, responseData);
            throw new CrawlingAccessException("I/O exception(" + e.getMessage() + "): " + UserInfoUtil.removeUserInfo(url), e);
        } catch (final CrawlerSystemException e) {
            closeResources(httpRequest, responseData);
            throw e;
        } catch (final Exception e) {
            closeResources(httpRequest, responseData);
            throw new CrawlerSystemException("Failed to access " + UserInfoUtil.removeUserInfo(url), e);
        } finally {
            EntityUtils.consumeQuietly(httpEntity);
        }
    }

    /**
     * Closes resources associated with the HTTP request.
     *
     * @param httpRequest The HTTP request to abort
     * @param responseData The response data to close
     */
    protected void closeResources(final HttpUriRequest httpRequest, final ResponseData responseData) {
        CloseableUtil.closeQuietly(responseData);
        httpRequest.abort();
    }

    /**
     * Checks if the HTTP status code indicates a redirect.
     *
     * @param httpStatusCode The HTTP status code to check
     * @return True if the status code indicates a redirect, false otherwise
     */
    protected boolean isRedirectHttpStatus(final int httpStatusCode) {
        return redirectHttpStatusPattern.matcher(Integer.toString(httpStatusCode)).matches();
    }

    /**
     * Executes the HTTP client request.
     *
     * @param httpRequest The HTTP request to execute
     * @return The HTTP response
     * @throws IOException If an I/O error occurs
     */
    protected HttpResponse executeHttpClient(final HttpUriRequest httpRequest) throws IOException {
        return httpClient.execute(httpRequest, new BasicHttpContext(httpClientContext));
    }

    /** Thread-local SimpleDateFormat for parsing non-standard date formats */
    private static final ThreadLocal<SimpleDateFormat> DATE_FORMAT_HOLDER =
            ThreadLocal.withInitial(() -> new SimpleDateFormat("EEE, d MMM yyyy HH:mm:ss Z", Locale.ENGLISH));

    /**
     * Parses the last modified date from a string value.
     * First attempts to parse using Apache DateUtils (which supports RFC 1123, RFC 1036, and ANSI C formats).
     * Falls back to a custom pattern for non-standard formats.
     *
     * @param value The date string to parse
     * @return The parsed date, or null if parsing fails
     */
    protected Date parseLastModifiedDate(final String value) {
        // Try Apache DateUtils first (handles standard HTTP date formats)
        final Date date = DateUtils.parseDate(value);
        if (date != null) {
            return date;
        }
        // Fallback to custom pattern for non-standard formats (e.g., single-digit day)
        try {
            return DATE_FORMAT_HOLDER.get().parse(value);
        } catch (final ParseException e) {
            return null;
        }
    }

    /**
     * Builds the HTTP route planner with proxy configuration.
     * Hosts matching {@link #NON_PROXY_HOSTS_PROPERTY}, or the {@code http.nonProxyHosts} system
     * property when it is not set, are connected to directly.
     *
     * @return The configured route planner, or null if no proxy is configured
     */
    protected HttpRoutePlanner buildRoutePlanner() {
        if (routePlanner != null) {
            return routePlanner;
        }

        // proxy
        final String proxyHost = getInitParameter(PROXY_HOST_PROPERTY, this.proxyHost, String.class);
        final Integer proxyPort = getInitParameter(PROXY_PORT_PROPERTY, this.proxyPort, Integer.class);
        if (proxyHost != null && proxyPort != null) {
            final HttpHost proxy = new HttpHost(proxyHost, proxyPort);
            final String nonProxyHosts =
                    getInitParameter(NON_PROXY_HOSTS_PROPERTY, System.getProperty(NON_PROXY_HOSTS_SYSTEM_PROPERTY), String.class);
            final DefaultProxyRoutePlanner defaultRoutePlanner = new DefaultProxyRoutePlanner(proxy) {
                @Override
                protected HttpHost determineProxy(final HttpHost target, final HttpRequest request, final HttpContext context)
                        throws HttpException {
                    if (isNonProxyHost(target.getHostName(), nonProxyHosts)) {
                        return null;
                    }
                    return super.determineProxy(target, request, context);
                }
            };

            final Credentials credentials = getProxyCredentials();
            if (credentials != null) {
                credentialsProvider.setCredentials(new AuthScope(proxyHost, proxyPort), credentials);
                final AuthScheme authScheme = getInitParameter(PROXY_AUTH_SCHEME_PROPERTY, proxyAuthScheme, AuthScheme.class);
                if (authScheme != null) {
                    authCache.put(proxy, authScheme);
                }
            }
            return defaultRoutePlanner;
        }
        return null;
    }

    /**
     * Sets the connection timeout in milliseconds.
     *
     * @param connectionTimeout The connection timeout
     */
    public void setConnectionTimeout(final Integer connectionTimeout) {
        this.connectionTimeout = connectionTimeout;
    }

    /**
     * Sets the maximum total number of connections.
     *
     * @param maxTotalConnections The maximum total connections
     */
    public void setMaxTotalConnections(final Integer maxTotalConnections) {
        this.maxTotalConnections = maxTotalConnections;
    }

    /**
     * Sets the maximum connections per route.
     *
     * @param maxConnectionsPerRoute The maximum connections per route
     */
    public void setMaxConnectionsPerRoute(final Integer maxConnectionsPerRoute) {
        this.maxConnectionsPerRoute = maxConnectionsPerRoute;
    }

    /**
     * Sets the socket timeout in milliseconds.
     *
     * @param soTimeout The socket timeout
     */
    public void setSoTimeout(final Integer soTimeout) {
        this.soTimeout = soTimeout;
    }

    /**
     * Sets the cookie specification to use.
     *
     * @param cookieSpec The cookie specification
     */
    public void setCookieSpec(final String cookieSpec) {
        this.cookieSpec = cookieSpec;
    }

    /**
     * Sets the user agent string.
     *
     * @param userAgent The user agent string
     */
    public void setUserAgent(final String userAgent) {
        this.userAgent = userAgent;
    }

    /**
     * Sets the proxy host name.
     *
     * @param proxyHost The proxy host name
     */
    public void setProxyHost(final String proxyHost) {
        this.proxyHost = proxyHost;
    }

    /**
     * Sets the proxy port number.
     *
     * @param proxyPort The proxy port number
     */
    public void setProxyPort(final Integer proxyPort) {
        this.proxyPort = proxyPort;
    }

    /**
     * Sets the proxy authentication scheme.
     *
     * @param proxyAuthScheme The proxy authentication scheme
     */
    public void setProxyAuthScheme(final AuthScheme proxyAuthScheme) {
        this.proxyAuthScheme = proxyAuthScheme;
    }

    /**
     * Sets the proxy credentials.
     *
     * @param proxyCredentials The proxy credentials
     */
    public void setProxyCredentials(final Credentials proxyCredentials) {
        this.proxyCredentials = proxyCredentials;
    }

    /**
     * Sets the default MIME type for unknown content.
     *
     * @param defaultMimeType The default MIME type
     */
    public void setDefaultMimeType(final String defaultMimeType) {
        this.defaultMimeType = defaultMimeType;
    }

    /**
     * Sets the cookie store for managing cookies.
     *
     * @param cookieStore The cookie store
     */
    public void setCookieStore(final CookieStore cookieStore) {
        this.cookieStore = cookieStore;
    }

    /**
     * Sets the HTTP client context for requests.
     *
     * @param httpClientContext The HTTP client context
     */
    public void setHttpClientContext(final HttpClientContext httpClientContext) {
        this.httpClientContext = httpClientContext;
    }

    /**
     * Sets the authentication scheme provider map.
     *
     * @param authSchemeProviderMap The authentication scheme provider map
     */
    public void setAuthSchemeProviderMap(final Map<String, AuthSchemeProvider> authSchemeProviderMap) {
        this.authSchemeProviderMap = authSchemeProviderMap;
    }

    /**
     * Sets the connection check interval in seconds.
     *
     * @param connectionCheckInterval The connection check interval
     */
    public void setConnectionCheckInterval(final int connectionCheckInterval) {
        this.connectionCheckInterval = connectionCheckInterval;
    }

    /**
     * Sets the idle connection timeout in milliseconds.
     *
     * @param idleConnectionTimeout The idle connection timeout
     */
    public void setIdleConnectionTimeout(final long idleConnectionTimeout) {
        this.idleConnectionTimeout = idleConnectionTimeout;
    }

    /**
     * Sets the pattern for matching HTTP redirect status codes.
     *
     * @param redirectHttpStatusPattern The redirect HTTP status pattern
     */
    public void setRedirectHttpStatusPattern(final Pattern redirectHttpStatusPattern) {
        this.redirectHttpStatusPattern = redirectHttpStatusPattern;
    }

    /**
     * Sets whether to use robots.txt disallow rules.
     *
     * @param useRobotsTxtDisallows True to use disallow rules, false otherwise
     */
    public void setUseRobotsTxtDisallows(final boolean useRobotsTxtDisallows) {
        this.useRobotsTxtDisallows = useRobotsTxtDisallows;
    }

    /**
     * Sets whether to use robots.txt allow rules.
     *
     * @param useRobotsTxtAllows True to use allow rules, false otherwise
     */
    public void setUseRobotsTxtAllows(final boolean useRobotsTxtAllows) {
        this.useRobotsTxtAllows = useRobotsTxtAllows;
    }

    /**
     * Sets the credentials provider for authentication.
     *
     * @param credentialsProvider The credentials provider
     */
    public void setCredentialsProvider(final CredentialsProvider credentialsProvider) {
        this.credentialsProvider = credentialsProvider;
    }

    /**
     * Sets the authentication cache.
     *
     * @param authCache The authentication cache
     */
    public void setAuthCache(final AuthCache authCache) {
        this.authCache = authCache;
    }

    /**
     * Sets the HTTP route planner.
     *
     * @param routePlanner The HTTP route planner
     */
    public void setRoutePlanner(final HttpRoutePlanner routePlanner) {
        this.routePlanner = routePlanner;
    }

    /**
     * Sets whether HTTP redirects are enabled.
     *
     * @param redirectsEnabled True to enable redirects, false otherwise
     */
    public void setRedirectsEnabled(final boolean redirectsEnabled) {
        this.redirectsEnabled = redirectsEnabled;
    }

    /**
     * Sets the cookie specification registry.
     *
     * @param cookieSpecRegistry The cookie specification registry
     */
    public void setCookieSpecRegistry(final Lookup<CookieSpecProvider> cookieSpecRegistry) {
        this.cookieSpecRegistry = cookieSpecRegistry;
    }

    /**
     * Sets the cookie date patterns for parsing.
     *
     * @param cookieDatePatterns The cookie date patterns
     */
    public void setCookieDatePatterns(final String[] cookieDatePatterns) {
        this.cookieDatePatterns = cookieDatePatterns;
    }

    /**
     * Sets the DNS resolver for hostname resolution.
     *
     * @param dnsResolver The DNS resolver
     */
    public void setDnsResolver(final DnsResolver dnsResolver) {
        this.dnsResolver = dnsResolver;
    }

    /**
     * Sets the SSL socket factory.
     * @param sslSocketFactory The SSL socket factory.
     */
    public void setSslSocketFactory(final LayeredConnectionSocketFactory sslSocketFactory) {
        this.sslSocketFactory = sslSocketFactory;
    }

    /**
     * Retrieves authentication configuration, supporting both native Hc4Authentication[]
     * and common WebAuthenticationConfig[] POJO types.
     *
     * @return array of Hc4Authentication objects
     */
    protected Hc4Authentication[] getAuthenticationArray() {
        if (initParamMap == null) {
            return new Hc4Authentication[0];
        }
        final Object value = initParamMap.get(AUTHENTICATIONS_PROPERTY);
        if (value == null) {
            return new Hc4Authentication[0];
        }

        // If already HC4 Hc4Authentication[], return directly
        if (value instanceof Hc4Authentication[]) {
            return (Hc4Authentication[]) value;
        }

        // If common POJO config, convert to HC4
        if (value instanceof WebAuthenticationConfig[]) {
            return convertFromConfig((WebAuthenticationConfig[]) value);
        }

        logger.warn("Unknown authentication type: type={}", value.getClass().getName());
        return new Hc4Authentication[0];
    }

    /**
     * Converts WebAuthenticationConfig POJO array to Hc4Authentication array.
     *
     * @param configs array of WebAuthenticationConfig
     * @return array of Hc4Authentication objects
     */
    protected Hc4Authentication[] convertFromConfig(final WebAuthenticationConfig[] configs) {
        final List<Hc4Authentication> result = new ArrayList<>();
        for (final WebAuthenticationConfig config : configs) {
            try {
                final AuthScope authScope = new AuthScope(config.getHost(), config.getPort(), config.getRealm(), config.getScheme());

                final Credentials credentials = convertCredentials(config.getCredentials());

                AuthScheme authScheme = null;
                if (config.getAuthSchemeType() == WebAuthenticationConfig.AuthSchemeType.FORM && config.getFormParameters() != null) {
                    authScheme = new Hc4FormScheme(config.getFormParameters());
                } else if (config.getAuthSchemeType() == WebAuthenticationConfig.AuthSchemeType.NTLM) {
                    final Properties props = new Properties();
                    final Map<String, String> ntlmParams = config.getNtlmParameters();
                    if (ntlmParams != null) {
                        ntlmParams.forEach(props::setProperty);
                    }
                    authScheme = new NTLMScheme(new JcifsEngine(props));
                }

                result.add(new Hc4Authentication(authScope, credentials, authScheme));
            } catch (final Exception e) {
                logger.warn("Failed to convert authentication config: config={}", config, e);
            }
        }
        return result.toArray(new Hc4Authentication[0]);
    }

    /**
     * Resolves the credentials to authenticate with the configured proxy.
     *
     * <p>{@link WebAuthenticationConfig} is the library-independent shape a crawl config configures a
     * proxy authentication in. Credentials set on this client directly are still accepted.</p>
     *
     * <p>The value is matched with {@code instanceof} rather than read through
     * {@code getInitParameter}, which casts unchecked: a value of a shape the cast does not name threw
     * {@link ClassCastException} instead of being ignored, which failed the crawl rather than the proxy
     * authentication.</p>
     *
     * @return The proxy credentials, or null when none are configured.
     */
    protected Credentials getProxyCredentials() {
        final Object value = initParamMap != null ? initParamMap.get(PROXY_CREDENTIALS_PROPERTY) : null;
        if (value == null) {
            return proxyCredentials;
        }
        if (value instanceof final WebAuthenticationConfig config) {
            return convertCredentials(config.getCredentials());
        }
        if (value instanceof final Credentials credentials) {
            return credentials;
        }
        logger.warn("Unknown proxy credentials type: type={}", value.getClass().getName());
        return proxyCredentials;
    }

    /**
     * Converts CredentialsConfig POJO to HC4 Credentials.
     *
     * @param config the credentials configuration
     * @return HC4 Credentials object, or null if config is null
     */
    protected Credentials convertCredentials(final CredentialsConfig config) {
        if (config == null) {
            return null;
        }
        if (config.getType() == CredentialsConfig.CredentialsType.NTLM) {
            return new NTCredentials(config.getUsername(), config.getPassword(), config.getWorkstation(), config.getDomain());
        }
        return new UsernamePasswordCredentials(config.getUsername(), config.getPassword());
    }
}
