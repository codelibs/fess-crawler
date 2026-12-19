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
import java.net.InetSocketAddress;
import java.net.NoRouteToHostException;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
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
import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.auth.AuthCache;
import org.apache.hc.client5.http.auth.AuthScheme;
import org.apache.hc.client5.http.auth.AuthSchemeFactory;
import org.apache.hc.client5.http.auth.AuthScope;
import org.apache.hc.client5.http.auth.Credentials;
import org.apache.hc.client5.http.auth.CredentialsStore;
import org.apache.hc.client5.http.auth.NTCredentials;
import org.apache.hc.client5.http.auth.UsernamePasswordCredentials;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.classic.methods.HttpHead;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.cookie.BasicCookieStore;
import org.apache.hc.client5.http.cookie.Cookie;
import org.apache.hc.client5.http.cookie.CookieSpecFactory;
import org.apache.hc.client5.http.cookie.CookieStore;
import org.apache.hc.client5.http.cookie.StandardCookieSpec;
import org.apache.hc.client5.http.impl.auth.BasicAuthCache;
import org.apache.hc.client5.http.impl.auth.BasicCredentialsProvider;
import org.apache.hc.client5.http.impl.DefaultAuthenticationStrategy;
import org.apache.hc.client5.http.impl.DefaultHttpRequestRetryStrategy;
import org.apache.hc.client5.http.auth.StandardAuthScheme;
import org.apache.hc.client5.http.impl.auth.BasicSchemeFactory;
import org.apache.hc.client5.http.impl.auth.BearerSchemeFactory;
import org.apache.hc.client5.http.impl.auth.DigestSchemeFactory;
import org.apache.hc.client5.http.impl.auth.NTLMScheme;
import org.codelibs.fess.crawler.client.http.ntlm.Hc5JcifsEngine;
import org.codelibs.fess.crawler.client.http.ntlm.Hc5NTLMSchemeFactory;
import org.apache.hc.client5.http.impl.auth.BasicScheme;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.apache.hc.client5.http.impl.cookie.IgnoreCookieSpecFactory;
import org.apache.hc.client5.http.impl.cookie.RFC6265CookieSpecFactory;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.impl.routing.DefaultProxyRoutePlanner;
import org.apache.hc.client5.http.protocol.HttpClientContext;
import org.apache.hc.client5.http.psl.PublicSuffixMatcher;
import org.apache.hc.client5.http.psl.PublicSuffixMatcherLoader;
import org.apache.hc.client5.http.routing.HttpRoutePlanner;
import org.apache.hc.client5.http.ssl.ClientTlsStrategyBuilder;
import org.apache.hc.client5.http.ssl.HostnameVerificationPolicy;
import org.apache.hc.client5.http.ssl.TrustAllStrategy;
import org.apache.hc.core5.http.ClassicHttpRequest;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.HttpException;
import org.apache.hc.core5.http.HttpHost;
import org.apache.hc.core5.http.HttpResponse;
import org.apache.hc.core5.http.config.Lookup;
import org.apache.hc.core5.http.config.RegistryBuilder;
import org.apache.hc.core5.http.io.SocketConfig;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.apache.hc.core5.http.message.BasicHeader;
import org.apache.hc.core5.http.protocol.HttpContext;
import org.apache.hc.core5.ssl.SSLContextBuilder;
import org.apache.hc.core5.util.Timeout;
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
import org.codelibs.fess.crawler.client.http.config.CredentialsConfig;
import org.codelibs.fess.crawler.client.http.config.WebAuthenticationConfig;
import org.codelibs.fess.crawler.client.http.conn.Hc5IdnDnsResolver;
import org.codelibs.fess.crawler.client.http.Hc4Authentication;
import org.codelibs.fess.crawler.client.http.form.Hc4FormScheme;
import org.codelibs.fess.crawler.client.http.form.Hc5FormScheme;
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
 * Hc5HttpClient is an HTTP client implementation using Apache HttpComponents 5.x.
 * It extends {@link HcHttpClient} and provides various configurations and settings
 * for making HTTP requests, including connection timeouts, proxy settings, user agent,
 * request headers, cookie management, and SSL configurations. The client also supports
 * robots.txt parsing and form-based authentication schemes.
 *
 * @see HcHttpClient
 */
public class Hc5HttpClient extends HcHttpClient {

    /** Logger instance for this class */
    private static final Logger logger = LogManager.getLogger(Hc5HttpClient.class);

    /**
     * Constructs a new Hc5HttpClient.
     */
    public Hc5HttpClient() {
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

    /** The context of the requests of each thread, taken over from {@link #httpClientContext}. */
    private final ThreadLocal<HttpClientContext> requestContext = ThreadLocal.withInitial(this::createRequestContext);

    /** Proxy host name */
    protected String proxyHost;

    /** Proxy port number */
    protected Integer proxyPort;

    /** SOCKS proxy host name */
    protected String socksProxyHost;

    /** SOCKS proxy port number */
    protected Integer socksProxyPort;

    /** Proxy authentication scheme */
    protected AuthScheme proxyAuthScheme = new BasicScheme();

    /** Proxy credentials */
    protected Credentials proxyCredentials;

    /** Default MIME type for unknown content */
    protected String defaultMimeType = APPLICATION_OCTET_STREAM;

    /** Cookie store for managing cookies */
    protected CookieStore cookieStore = new BasicCookieStore();

    /** HTTP client connection manager */
    protected PoolingHttpClientConnectionManager clientConnectionManager;

    /** DNS resolver for hostname resolution */
    protected DnsResolver dnsResolver = new Hc5IdnDnsResolver();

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
    protected CredentialsStore credentialsProvider = new BasicCredentialsProvider();

    /** Authentication cache */
    protected AuthCache authCache = new BasicAuthCache();

    /** HTTP route planner */
    protected HttpRoutePlanner routePlanner;

    /** Whether HTTP redirects are enabled */
    protected boolean redirectsEnabled = false;

    /** Whether to ignore SSL certificate validation */
    protected boolean ignoreSslCertificate = false;

    /** Map of authentication scheme factories */
    protected Map<String, AuthSchemeFactory> authSchemeFactoryMap;

    /** Cookie specification registry */
    protected Lookup<CookieSpecFactory> cookieSpecRegistry;

    /** Cookie date patterns for parsing */
    protected String[] cookieDatePatterns;

    /**
     * Collects NTLM parameters from all NTLM authentication configurations.
     *
     * @return merged Properties if NTLM auth is found, null otherwise
     */
    protected Properties collectNtlmParameters() {
        if (initParamMap == null) {
            return null;
        }
        final Object value = initParamMap.get(AUTHENTICATIONS_PROPERTY);
        if (value == null) {
            return null;
        }

        Properties result = null;

        if (value instanceof WebAuthenticationConfig[]) {
            for (final WebAuthenticationConfig config : (WebAuthenticationConfig[]) value) {
                if (config.getAuthSchemeType() == WebAuthenticationConfig.AuthSchemeType.NTLM) {
                    if (result == null) {
                        result = new Properties();
                    }
                    final Map<String, String> ntlmParams = config.getNtlmParameters();
                    if (ntlmParams != null) {
                        ntlmParams.forEach(result::setProperty);
                    }
                }
            }
        } else if (value instanceof Hc5Authentication[]) {
            for (final Hc5Authentication auth : (Hc5Authentication[]) value) {
                if (auth.getAuthScheme() instanceof NTLMScheme) {
                    if (result == null) {
                        result = new Properties();
                    }
                }
            }
        }

        return result;
    }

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
            logger.debug("Initializing {}", Hc5HttpClient.class.getName());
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
        // 429 and 503 are returned to the crawler, which backs off per host, instead of being retried here
        httpClientBuilder.setRetryStrategy(new IoExceptionRetryStrategy());

        final Integer connectionTimeoutParam = getInitParameter(CONNECTION_TIMEOUT_PROPERTY, connectionTimeout, Integer.class);
        final Integer soTimeoutParam = getInitParameter(SO_TIMEOUT_PROPERTY, soTimeout, Integer.class);

        // Set response timeout (equivalent to socket timeout in HC4)
        if (soTimeoutParam != null) {
            requestConfigBuilder.setResponseTimeout(Timeout.ofMilliseconds(soTimeoutParam));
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

        // AuthSchemeFactory - build registry with defaults + NTLM if needed
        final RegistryBuilder<AuthSchemeFactory> authSchemeRegistryBuilder = RegistryBuilder.create();

        // Register default schemes
        authSchemeRegistryBuilder.register(StandardAuthScheme.BASIC, BasicSchemeFactory.INSTANCE);
        authSchemeRegistryBuilder.register(StandardAuthScheme.DIGEST, DigestSchemeFactory.INSTANCE);
        authSchemeRegistryBuilder.register(StandardAuthScheme.BEARER, BearerSchemeFactory.INSTANCE);

        // Check if NTLM authentication is configured and register factory
        final Properties ntlmProps = collectNtlmParameters();
        if (ntlmProps != null) {
            authSchemeRegistryBuilder.register(StandardAuthScheme.NTLM, new Hc5NTLMSchemeFactory(ntlmProps));
            if (logger.isDebugEnabled()) {
                logger.debug("Registered NTLM authentication scheme factory");
            }

            // Set custom authentication strategy with NTLM in preference list for both target and proxy
            final DefaultAuthenticationStrategy ntlmAuthStrategy = new DefaultAuthenticationStrategy() {
                private final List<String> schemePriority = Collections.unmodifiableList(Arrays.asList(StandardAuthScheme.BEARER,
                        StandardAuthScheme.DIGEST, StandardAuthScheme.NTLM, StandardAuthScheme.BASIC));

                @Override
                protected List<String> getSchemePriority() {
                    return schemePriority;
                }
            };
            httpClientBuilder.setTargetAuthenticationStrategy(ntlmAuthStrategy);
            httpClientBuilder.setProxyAuthenticationStrategy(ntlmAuthStrategy);
            if (logger.isDebugEnabled()) {
                logger.debug("Set custom authentication strategy with NTLM support for target and proxy");
            }
        }

        // Add any explicitly configured factories (may override defaults)
        @SuppressWarnings("unchecked")
        final Map<String, AuthSchemeFactory> factoryMap = getInitParameter(AUTH_SCHEME_PROVIDERS_PROPERTY, authSchemeFactoryMap, Map.class);
        if (factoryMap != null && !factoryMap.isEmpty()) {
            for (final Map.Entry<String, AuthSchemeFactory> entry : factoryMap.entrySet()) {
                authSchemeRegistryBuilder.register(entry.getKey(), entry.getValue());
            }
        }

        httpClientBuilder.setDefaultAuthSchemeRegistry(authSchemeRegistryBuilder.build());

        // Authentication
        final Hc5Authentication[] siteCredentialList = getAuthenticationArray();
        final List<Pair<Hc5FormScheme, Credentials>> formSchemeList = new ArrayList<>();
        for (final Hc5Authentication authentication : siteCredentialList) {
            final AuthScheme authScheme = authentication.getAuthScheme();
            if (authScheme instanceof Hc5FormScheme) {
                formSchemeList.add(new Pair<>((Hc5FormScheme) authScheme, authentication.getCredentials()));
            } else {
                final AuthScope authScope = authentication.getAuthScope();
                credentialsProvider.setCredentials(authScope, authentication.getCredentials());
                if (authScope.getHost() != null && authScheme != null) {
                    final HttpHost targetHost = new HttpHost(authScope.getSchemeName(), authScope.getHost(), authScope.getPort());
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
        } else {
            requestConfigBuilder.setCookieSpec(StandardCookieSpec.RELAXED);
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
        final Lookup<CookieSpecFactory> cookieSpecRegistryLookup = buildCookieSpecRegistry();
        httpClientBuilder.setDefaultCookieSpecRegistry(cookieSpecRegistryLookup);

        clientConnectionManager = buildConnectionManager(connectionTimeoutParam, soTimeoutParam);

        connectionMonitorTask = TimeoutManager.getInstance()
                .addTimeoutTarget(new Hc5ConnectionMonitorTarget(clientConnectionManager, idleConnectionTimeout), connectionCheckInterval,
                        true);

        final RequestConfig requestConfig = requestConfigBuilder.build();
        // robots.txt redirects are followed by RobotsTxtHelper, which counts them
        robotsTxtRequestConfig = RequestConfig.copy(requestConfig).setRedirectsEnabled(false).build();

        final CloseableHttpClient closeableHttpClient =
                httpClientBuilder.setConnectionManager(clientConnectionManager).setDefaultRequestConfig(requestConfig).build();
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
            final Hc5FormScheme scheme = p.getFirst();
            final Credentials credentials = p.getSecond();
            scheme.authenticate(credentials, (request, consumer) -> {

                // request header
                for (final Header header : requestHeaderList) {
                    request.addHeader(header);
                }

                HttpEntity httpEntity = null;
                try {
                    final ClassicHttpResponse response = closeableHttpClient.executeOpen(null, request, httpClientContext);
                    httpEntity = response.getEntity();
                    consumer.accept(response, httpEntity);
                } catch (final Exception e) {
                    logger.warn("Failed to authenticate with form-based authentication: scheme={}, url={}", scheme, request.getRequestUri(),
                            e);
                } finally {
                    try {
                        EntityUtils.consume(httpEntity);
                    } catch (final IOException e) {
                        // ignore
                    }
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
     * Converts POJO authentication configs to HC5 Hc5Authentication objects.
     * This method supports:
     * - Direct Hc5Authentication[] (returns as-is)
     * - WebAuthenticationConfig[] (converts to Hc5Authentication[])
     * - Hc4Authentication[] (converts for backward compatibility)
     *
     * @return the authentication array
     */
    protected Hc5Authentication[] getAuthenticationArray() {
        if (initParamMap == null) {
            return new Hc5Authentication[0];
        }
        final Object value = initParamMap.get(AUTHENTICATIONS_PROPERTY);
        if (value == null) {
            return new Hc5Authentication[0];
        }

        // If already HC5 Hc5Authentication[], return directly
        if (value instanceof Hc5Authentication[]) {
            return (Hc5Authentication[]) value;
        }

        // If common POJO config, convert to HC5
        if (value instanceof WebAuthenticationConfig[]) {
            return convertFromConfig((WebAuthenticationConfig[]) value);
        }

        // Backward compatibility: If HC4 Hc4Authentication[], convert to HC5
        if (value instanceof Hc4Authentication[]) {
            return convertFromHc4Authentication((Hc4Authentication[]) value);
        }

        logger.warn("Unknown authentication type: type={}", value.getClass().getName());
        return new Hc5Authentication[0];
    }

    /**
     * Converts WebAuthenticationConfig array to Hc5Authentication array.
     *
     * @param configs the POJO configurations
     * @return the HC5 authentication array
     */
    protected Hc5Authentication[] convertFromConfig(final WebAuthenticationConfig[] configs) {
        final List<Hc5Authentication> result = new ArrayList<>();
        for (final WebAuthenticationConfig config : configs) {
            try {
                final AuthScope authScope = new AuthScope(config.getScheme(), config.getHost(), config.getPort(), config.getRealm(), null // schemeName
                );

                final Credentials credentials = convertCredentials(config.getCredentials());

                AuthScheme authScheme = null;
                if (config.getAuthSchemeType() == WebAuthenticationConfig.AuthSchemeType.FORM) {
                    authScheme = new Hc5FormScheme(config.getFormParameters());
                } else if (config.getAuthSchemeType() == WebAuthenticationConfig.AuthSchemeType.NTLM) {
                    final Properties props = new Properties();
                    final Map<String, String> ntlmParams = config.getNtlmParameters();
                    if (ntlmParams != null) {
                        ntlmParams.forEach(props::setProperty);
                    }
                    authScheme = new NTLMScheme(new Hc5JcifsEngine(props));
                }

                result.add(new Hc5Authentication(authScope, credentials, authScheme));
            } catch (final Exception e) {
                logger.warn("Failed to convert authentication config: config={}", config, e);
            }
        }
        return result.toArray(new Hc5Authentication[0]);
    }

    /**
     * Converts CredentialsConfig to HC5 Credentials.
     *
     * @param config the credentials configuration
     * @return the HC5 credentials
     */
    protected Credentials convertCredentials(final CredentialsConfig config) {
        if (config == null) {
            return null;
        }
        if (config.getType() == CredentialsConfig.CredentialsType.NTLM) {
            return createNtCredentials(config.getUsername(), config.getPassword() != null ? config.getPassword().toCharArray() : null,
                    config.getWorkstation(), config.getDomain());
        }
        return new UsernamePasswordCredentials(config.getUsername(),
                config.getPassword() != null ? config.getPassword().toCharArray() : null);
    }

    /**
     * Creates NTLM credentials that carry the given workstation.
     *
     * <p>HttpClient 5 ignores the workstation argument of the {@link NTCredentials} constructors and
     * reports the host name of the local machine instead, which is then what the NTLM messages carry.
     * When a workstation is configured, the returned credentials report it. Without one, the local
     * host name stays in place.</p>
     *
     * @param username the user name
     * @param password the password
     * @param workstation the workstation name to send, or blank to keep the local host name
     * @param domain the domain
     * @return the NTLM credentials
     */
    protected static NTCredentials createNtCredentials(final String username, final char[] password, final String workstation,
            final String domain) {
        if (StringUtil.isBlank(workstation)) {
            return new NTCredentials(username, password, workstation, domain);
        }
        return new NTCredentials(username, password, workstation, domain) {
            private static final long serialVersionUID = 1L;

            @Override
            public String getWorkstation() {
                return workstation;
            }
        };
    }

    /**
     * Resolves the credentials to authenticate with the configured proxy.
     *
     * <p>{@link WebAuthenticationConfig} is the library-independent shape a crawl config configures a
     * proxy authentication in. Credentials set on this client directly are still accepted, as is the
     * HC4 shape earlier callers handed over.</p>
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
        if (value instanceof final org.apache.http.auth.Credentials hc4Credentials) {
            return convertFromHc4Credentials(hc4Credentials);
        }
        logger.warn("Unknown proxy credentials type: type={}", value.getClass().getName());
        return proxyCredentials;
    }

    /**
     * Converts HC4 credentials to HC5 credentials.
     * This provides backward compatibility for existing configurations.
     *
     * @param hc4Credentials the HC4 credentials
     * @return the HC5 credentials, or null if the credentials are null or of an unknown type
     */
    protected Credentials convertFromHc4Credentials(final org.apache.http.auth.Credentials hc4Credentials) {
        if (hc4Credentials instanceof final org.apache.http.auth.NTCredentials nt) {
            return createNtCredentials(nt.getUserName(), nt.getPassword() != null ? nt.getPassword().toCharArray() : null,
                    nt.getWorkstation(), nt.getDomain());
        }
        if (hc4Credentials instanceof final org.apache.http.auth.UsernamePasswordCredentials up) {
            return new UsernamePasswordCredentials(up.getUserName(), up.getPassword() != null ? up.getPassword().toCharArray() : null);
        }
        return null;
    }

    /**
     * Converts HC4 Hc4Authentication array to HC5 Hc5Authentication array.
     * This provides backward compatibility for existing configurations.
     *
     * @param hc4Auths the HC4 authentication array
     * @return the HC5 authentication array
     */
    protected Hc5Authentication[] convertFromHc4Authentication(final Hc4Authentication[] hc4Auths) {
        final List<Hc5Authentication> result = new ArrayList<>();
        for (final Hc4Authentication hc4Auth : hc4Auths) {
            try {
                final org.apache.http.auth.AuthScope hc4Scope = hc4Auth.getAuthScope();
                final AuthScope hc5Scope =
                        new AuthScope(hc4Scope.getScheme(), hc4Scope.getHost(), hc4Scope.getPort(), hc4Scope.getRealm(), null);

                final Credentials hc5Creds = convertFromHc4Credentials(hc4Auth.getCredentials());

                AuthScheme hc5AuthScheme = null;
                final org.apache.http.auth.AuthScheme hc4AuthScheme = hc4Auth.getAuthScheme();
                if (hc4AuthScheme instanceof Hc4FormScheme) {
                    hc5AuthScheme = convertFormScheme((Hc4FormScheme) hc4AuthScheme);
                }

                result.add(new Hc5Authentication(hc5Scope, hc5Creds, hc5AuthScheme));
            } catch (final Exception e) {
                logger.warn("Failed to convert HC4 authentication: auth={}", hc4Auth, e);
            }
        }
        return result.toArray(new Hc5Authentication[0]);
    }

    /**
     * Converts Hc4FormScheme to Hc5FormScheme.
     *
     * @param hc4Form the HC4 form scheme
     * @return the HC5 form scheme
     */
    protected Hc5FormScheme convertFormScheme(final Hc4FormScheme hc4Form) {
        final Map<String, String> params = new HashMap<>();
        final String[] keys = { "encoding", "token_url", "token_pattern", "token_name", "token_method", "token_parameters", "login_method",
                "login_url", "login_parameters" };
        for (final String key : keys) {
            final String value = hc4Form.getParameter(key);
            if (value != null) {
                params.put(key, value);
            }
        }
        return new Hc5FormScheme(params);
    }

    /**
     * Builds the HTTP client connection manager with SSL and connection pool settings.
     *
     * @param connectionTimeoutParam The connection timeout in milliseconds
     * @param soTimeoutParam The socket timeout in milliseconds
     * @return The configured connection manager
     */
    protected PoolingHttpClientConnectionManager buildConnectionManager(final Integer connectionTimeoutParam,
            final Integer soTimeoutParam) {
        final long timeToLive = getInitParameter(TIME_TO_LIVE_PROPERTY, 5L, Long.class);
        final TimeUnit timeUnit = TimeUnit.valueOf(getInitParameter(TIME_TO_LIVE_TIME_UNIT_PROPERTY, "MINUTES", String.class));
        final int maxTotal = getInitParameter(MAX_TOTAL_CONNECTION_PROPERTY, 200, Integer.class);
        final int defaultMaxPerRoute = getInitParameter(DEFAULT_MAX_CONNECTION_PER_ROUTE_PROPERTY, 20, Integer.class);

        final PoolingHttpClientConnectionManagerBuilder builder = PoolingHttpClientConnectionManagerBuilder.create()
                .setMaxConnTotal(maxTotal)
                .setMaxConnPerRoute(defaultMaxPerRoute)
                .setDnsResolver(dnsResolver);

        // Connection config
        final ConnectionConfig.Builder connectionConfigBuilder = ConnectionConfig.custom().setTimeToLive(timeToLive, timeUnit);
        if (connectionTimeoutParam != null) {
            connectionConfigBuilder.setConnectTimeout(Timeout.ofMilliseconds(connectionTimeoutParam));
        }
        if (soTimeoutParam != null) {
            connectionConfigBuilder.setSocketTimeout(Timeout.ofMilliseconds(soTimeoutParam));
        }
        builder.setDefaultConnectionConfig(connectionConfigBuilder.build());

        // SOCKS proxy
        final String socksHost = getInitParameter(SOCKS_PROXY_HOST_PROPERTY, socksProxyHost, String.class);
        final Integer socksPort = getInitParameter(SOCKS_PROXY_PORT_PROPERTY, socksProxyPort, Integer.class);
        if (socksHost != null && socksPort != null) {
            builder.setDefaultSocketConfig(SocketConfig.custom().setSocksProxyAddress(new InetSocketAddress(socksHost, socksPort)).build());
        }

        // SSL
        if (getInitParameter(IGNORE_SSL_CERTIFICATE_PROPERTY, ignoreSslCertificate, Boolean.class)) {
            try {
                final SSLContext sslContext = SSLContextBuilder.create().loadTrustMaterial(TrustAllStrategy.INSTANCE).build();
                builder.setTlsSocketStrategy(ClientTlsStrategyBuilder.create()
                        .setSslContext(sslContext)
                        .setHostVerificationPolicy(HostnameVerificationPolicy.CLIENT)
                        .setHostnameVerifier((hostname, session) -> true)
                        .buildClassic());
                logger.warn(
                        "SSL certificate validation is disabled. This configuration is insecure and should only be used in development/testing environments.");
            } catch (final Exception e) {
                logger.warn("Failed to create SSL context with trust-all strategy: property={}", IGNORE_SSL_CERTIFICATE_PROPERTY, e);
            }
        }

        return builder.build();
    }

    /**
     * Builds the cookie specification registry.
     *
     * @return The configured cookie specification registry
     */
    protected Lookup<CookieSpecFactory> buildCookieSpecRegistry() {
        if (cookieSpecRegistry != null) {
            return cookieSpecRegistry;
        }

        final PublicSuffixMatcher publicSuffixMatcher = PublicSuffixMatcherLoader.getDefault();
        final RFC6265CookieSpecFactory laxStandardProvider =
                new RFC6265CookieSpecFactory(RFC6265CookieSpecFactory.CompatibilityLevel.RELAXED, publicSuffixMatcher);
        final RFC6265CookieSpecFactory strictStandardProvider =
                new RFC6265CookieSpecFactory(RFC6265CookieSpecFactory.CompatibilityLevel.STRICT, publicSuffixMatcher);
        final IgnoreCookieSpecFactory ignoreCookieSpecFactory = new IgnoreCookieSpecFactory();
        return RegistryBuilder.<CookieSpecFactory> create()//
                .register(StandardCookieSpec.RELAXED, laxStandardProvider)//
                .register(StandardCookieSpec.STRICT, strictStandardProvider)//
                .register("standard", laxStandardProvider)//
                .register("standard-strict", strictStandardProvider)//
                .register(StandardCookieSpec.IGNORE, ignoreCookieSpecFactory)//
                .register("ignoreCookies", ignoreCookieSpecFactory)//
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
                clientConnectionManager.close();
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
     * <p>
     * The request runs in a fresh {@link HttpClientContext} that carries over only the auth cache and the credentials
     * provider of the shared {@link #httpClientContext}. The client puts its default cookie store into a context which
     * has none, so cookies come from the store set on the builder. A fresh context is used because HttpClient 5 writes
     * a request's own {@link RequestConfig} into the context the request runs in: in a context kept for later requests,
     * the redirects-disabled configuration of this request would replace the default one.
     * </p>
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
        // A request configuration is stored into the context the request runs in, so robots.txt runs in a context of
        // its own instead of the one shared by the requests of this client.
        final HttpClientContext context = HttpClientContext.create();
        context.setAuthCache(httpClientContext.getAuthCache());
        context.setCredentialsProvider(httpClientContext.getCredentialsProvider());
        context.setCookieStore(httpClientContext.getCookieStore());

        HttpEntity httpEntity = null;
        try {
            final ClassicHttpResponse response = httpClient.executeOpen(null, httpGet, context);
            httpEntity = response.getEntity();
            final int statusCode = response.getCode();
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
            httpGet.cancel();
            throw e;
        } finally {
            try {
                EntityUtils.consume(httpEntity);
            } catch (final IOException e) {
                // ignore
            }
        }
    }

    private static String getHeaderValue(final ClassicHttpResponse response, final String name) {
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
        final ClassicHttpRequest httpGet = createHttpGet(url);
        request.getHeaders().forEach(httpGet::setHeader);
        return doHttpMethod(url, httpGet);
    }

    private ClassicHttpRequest createHttpGet(final String url) {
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
        ClassicHttpRequest httpHead;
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
    public ResponseData doHttpMethod(final String url, final ClassicHttpRequest httpRequest) {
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
    protected ResponseData processHttpMethod(final String url, final ClassicHttpRequest httpRequest) {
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
            final ClassicHttpResponse response = executeHttpClient(httpRequest);
            httpEntity = response.getEntity();

            final int httpStatusCode = response.getCode();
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
                    if (httpRequest instanceof final org.apache.hc.core5.concurrent.Cancellable cancellable) {
                        cancellable.cancel();
                    }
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
                                    .setPrefix("crawler-Hc5HttpClient-")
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
            for (final Header header : response.getHeaders()) {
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
            try {
                EntityUtils.consume(httpEntity);
            } catch (final IOException e) {
                // ignore
            }
        }
    }

    /**
     * Closes resources associated with the HTTP request.
     *
     * @param httpRequest The HTTP request to abort
     * @param responseData The response data to close
     */
    protected void closeResources(final ClassicHttpRequest httpRequest, final ResponseData responseData) {
        CloseableUtil.closeQuietly(responseData);
        if (httpRequest instanceof org.apache.hc.core5.concurrent.Cancellable) {
            ((org.apache.hc.core5.concurrent.Cancellable) httpRequest).cancel();
        }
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
    protected ClassicHttpResponse executeHttpClient(final ClassicHttpRequest httpRequest) throws IOException {
        return httpClient.executeOpen(null, httpRequest, requestContext.get());
    }

    /**
     * Creates the context which the requests of one thread run in. A context holds the state of the authentication
     * exchange and of the request being executed, so the threads sharing this client must not share it. It takes the
     * auth cache, the credentials provider and the cookie store of {@link #httpClientContext}.
     *
     * @return A new context
     */
    protected HttpClientContext createRequestContext() {
        final HttpClientContext context = HttpClientContext.create();
        context.setAuthCache(httpClientContext.getAuthCache());
        context.setCredentialsProvider(httpClientContext.getCredentialsProvider());
        context.setCookieStore(httpClientContext.getCookieStore());
        return context;
    }

    /**
     * Retries a request after a recoverable I/O error as {@link DefaultHttpRequestRetryStrategy} does (once, for
     * idempotent requests), but never re-executes a request because of its response status. The default
     * strategy retries 429 and 503 and sleeps for their Retry-After in the crawler thread; here the response is returned
     * to the crawler, which backs off per host.
     */
    protected static class IoExceptionRetryStrategy extends DefaultHttpRequestRetryStrategy {

        /**
         * Creates a strategy with the defaults of {@link DefaultHttpRequestRetryStrategy}.
         */
        public IoExceptionRetryStrategy() {
            super();
        }

        @Override
        public boolean retryRequest(final HttpResponse response, final int execCount, final HttpContext context) {
            return false;
        }
    }

    /** Thread-local SimpleDateFormat for parsing non-standard date formats */
    private static final ThreadLocal<SimpleDateFormat> DATE_FORMAT_HOLDER =
            ThreadLocal.withInitial(() -> new SimpleDateFormat("EEE, d MMM yyyy HH:mm:ss Z", Locale.ENGLISH));

    /** RFC 1123 date formatter */
    private static final DateTimeFormatter RFC_1123_FORMATTER =
            DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.ENGLISH).withZone(ZoneId.of("GMT"));

    /**
     * Parses the last modified date from a string value.
     * Supports RFC 1123, RFC 1036, and ANSI C date formats.
     * Falls back to a custom pattern for non-standard formats.
     *
     * @param value The date string to parse
     * @return The parsed date, or null if parsing fails
     */
    protected Date parseLastModifiedDate(final String value) {
        // Try RFC 1123 format first
        try {
            final Instant instant = Instant.from(RFC_1123_FORMATTER.parse(value));
            return Date.from(instant);
        } catch (final DateTimeParseException e) {
            // Try fallback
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
                protected HttpHost determineProxy(final HttpHost target, final HttpContext context) throws HttpException {
                    if (isNonProxyHost(target.getHostName(), nonProxyHosts)) {
                        return null;
                    }
                    return super.determineProxy(target, context);
                }
            };

            final Credentials credentials = getProxyCredentials();
            if (credentials != null) {
                credentialsProvider.setCredentials(new AuthScope(proxyHost, proxyPort), credentials);
                final AuthScheme authScheme = getInitParameter(PROXY_AUTH_SCHEME_PROPERTY, proxyAuthScheme, AuthScheme.class);
                if (authScheme instanceof final BasicScheme basicScheme) {
                    // A cached scheme is used preemptively with the credentials it holds, not those of
                    // the credentials provider, so a Basic scheme is cached only once it holds them.
                    if (credentials instanceof UsernamePasswordCredentials) {
                        basicScheme.initPreemptive(credentials);
                        authCache.put(proxy, basicScheme);
                    }
                } else if (authScheme != null) {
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
     * Sets the cookie specification registry.
     *
     * @param cookieSpecRegistry The cookie specification registry
     */
    public void setCookieSpecRegistry(final Lookup<CookieSpecFactory> cookieSpecRegistry) {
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
     * Sets the authentication scheme factory map.
     *
     * @param authSchemeFactoryMap The authentication scheme factory map
     */
    public void setAuthSchemeFactoryMap(final Map<String, AuthSchemeFactory> authSchemeFactoryMap) {
        this.authSchemeFactoryMap = authSchemeFactoryMap;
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
     * Sets the SOCKS proxy host name. The SOCKS proxy is used without authentication.
     *
     * @param socksProxyHost The SOCKS proxy host name
     */
    public void setSocksProxyHost(final String socksProxyHost) {
        this.socksProxyHost = socksProxyHost;
    }

    /**
     * Sets the SOCKS proxy port number.
     *
     * @param socksProxyPort The SOCKS proxy port number
     */
    public void setSocksProxyPort(final Integer socksProxyPort) {
        this.socksProxyPort = socksProxyPort;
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
     * Sets the HTTP client context for requests. Set it before the first request: a thread keeps the context which it
     * has taken over from the previous one.
     *
     * @param httpClientContext The HTTP client context
     */
    public void setHttpClientContext(final HttpClientContext httpClientContext) {
        this.httpClientContext = httpClientContext;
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
    public void setCredentialsProvider(final CredentialsStore credentialsProvider) {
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
     * Sets the DNS resolver for hostname resolution.
     *
     * @param dnsResolver The DNS resolver
     */
    public void setDnsResolver(final DnsResolver dnsResolver) {
        this.dnsResolver = dnsResolver;
    }

    /**
     * Sets whether to ignore SSL certificate validation.
     *
     * @param ignoreSslCertificate True to ignore SSL certificate validation, false otherwise
     */
    public void setIgnoreSslCertificate(final boolean ignoreSslCertificate) {
        this.ignoreSslCertificate = ignoreSslCertificate;
    }
}
