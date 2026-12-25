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
package org.codelibs.fess.crawler.entity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.codelibs.core.lang.StringUtil;

/**
 * Represents a robots.txt file parser and handler.
 * This class manages the rules defined in a robots.txt file, including user agent directives,
 * allowed/disallowed paths, crawl delays, and sitemap URLs.
 *
 * <p>The robots.txt protocol is implemented according to the standard specification,
 * supporting pattern matching for user agents, path-based access control, and crawl delay settings.</p>
 *
 * <p>Key features:</p>
 * <ul>
 *   <li>Supports multiple user-agent directives with pattern matching</li>
 *   <li>Handles Allow and Disallow rules for path-based access control</li>
 *   <li>Manages crawl delay settings per user agent</li>
 *   <li>Stores sitemap URLs listed in robots.txt</li>
 * </ul>
 *
 * <p>The class uses case-insensitive pattern matching for user agents and supports
 * wildcard characters (*) in user agent strings. When multiple directives match a user agent,
 * the most specific (longest) match is used.</p>
 *
 */
public class RobotsTxt {
    private static final String ALL_BOTS = "*";

    /** The directives, in the order added. */
    protected final List<Directive> directives = new ArrayList<>();

    /** List of sitemap URLs found in the robots.txt file. */
    private final List<String> sitemapList = new ArrayList<>();

    /**
     * Creates a new RobotsTxt instance.
     */
    public RobotsTxt() {
        // Default constructor
    }

    /**
     * Checks if access to a given path is allowed for a specific user agent according to robots.txt rules.
     *
     * @param path The path to check for access permission
     * @param userAgent The user agent string to check against robots.txt directives
     * @return true if access is allowed, false if access is disallowed by robots.txt rules.
     *         Returns true if no matching directive is found for the user agent.
     */
    public boolean allows(final String path, final String userAgent) {
        final Directive directive = getMatchedDirective(userAgent);
        if (directive == null) {
            return true;
        }
        return directive.allows(path);
    }

    /**
     * Gets the crawl delay value for the specified user agent from robots.txt.
     * The crawl delay specifies the time (in seconds) to wait between successive requests.
     *
     * @param userAgent The user agent string to match against robots.txt directives
     * @return The crawl delay value in seconds. Returns 0 if no matching directive is found
     *         or no crawl delay is specified for the matching directive.
     */
    public int getCrawlDelay(final String userAgent) {
        final Directive directive = getMatchedDirective(userAgent);
        if (directive == null) {
            return 0;
        }
        return directive.getCrawlDelay();
    }

    /**
     * Gets the crawl delay value for the specified user agent from robots.txt in milliseconds.
     * Unlike {@link #getCrawlDelay(String)}, fractional seconds such as {@code Crawl-delay: 0.5} are preserved.
     *
     * @param userAgent The user agent string to match against robots.txt directives
     * @return The crawl delay value in milliseconds. Returns 0 if no matching directive is found
     *         or no crawl delay is specified for the matching directive.
     */
    public long getCrawlDelayMillis(final String userAgent) {
        final Directive directive = getMatchedDirective(userAgent);
        if (directive == null) {
            return 0;
        }
        return directive.getCrawlDelayMillis();
    }

    /**
     * Gets the interval between two requests derived from Request-rate for the specified user agent, in milliseconds.
     * {@code Request-rate: 1/10} is 10000 and {@code Request-rate: 100/15 m} is 9000. A Request-rate limited to a time of day
     * counts only while that time of day lasts.
     *
     * @param userAgent The user agent string to match against robots.txt directives
     * @param nowMillis The current time in milliseconds since the epoch
     * @return The interval in milliseconds. Returns 0 if no matching directive is found
     *         or no Request-rate applies to the matching directive at that time.
     */
    public long getRequestRateMillis(final String userAgent, final long nowMillis) {
        final Directive directive = getMatchedDirective(userAgent);
        if (directive == null) {
            return 0;
        }
        return directive.getRequestRateMillis(nowMillis);
    }

    /**
     * Returns the most specific directive matching the given user agent.
     * The method finds the longest matching user agent pattern in the directives,
     * excluding the general "*" pattern which matches all bots.
     *
     * @param userAgent the user agent string to match against directives,
     *                 can be null (treated as empty string)
     * @return the most specific matching directive, or null if no directive matches
     */
    public Directive getMatchedDirective(final String userAgent) {
        final String target;
        if (userAgent == null) {
            target = StringUtil.EMPTY;
        } else {
            target = userAgent;
        }

        int maxUaLength = -1;
        Directive matchedDirective = null;
        for (final Directive directive : directives) {
            final String ua = directive.getUserAgent();
            // The pattern may appear anywhere in the user agent, hence the leading wildcard
            if (new WildcardPattern("*" + ua, false, true).matches(target)) {
                int uaLength = 0;
                if (!ALL_BOTS.equals(ua)) {
                    uaLength = ua.length();
                }
                if (uaLength > maxUaLength) {
                    matchedDirective = directive;
                    maxUaLength = uaLength;
                }
            }
        }

        return matchedDirective;
    }

    /**
     * Retrieves the robots.txt directive for the specified user agent.
     *
     * @param userAgent The user agent string to look up in the directives
     * @return The Directive object matching the user agent, or null if no matching directive is found or if userAgent is null
     */
    public Directive getDirective(final String userAgent) {
        if (userAgent == null) {
            return null;
        }
        for (final Directive directive : directives) {
            if (userAgent.equals(directive.getUserAgent())) {
                return directive;
            }
        }
        return null;
    }

    /**
     * Adds a directive to the robots.txt rules. In its user agent, '*' matches any sequence of characters and the
     * case is ignored.
     *
     * @param directive The directive to add to the robots.txt rules
     */
    public void addDirective(final Directive directive) {
        directives.add(directive);
    }

    /**
     * Adds a sitemap URL to the list of sitemaps.
     *
     * @param url The URL of the sitemap to be added
     */
    public void addSitemap(final String url) {
        if (!sitemapList.contains(url)) {
            sitemapList.add(url);
        }
    }

    /**
     * Returns an array of sitemap URLs.
     *
     * @return an array of sitemap URLs
     */
    public String[] getSitemaps() {
        return sitemapList.toArray(new String[sitemapList.size()]);
    }

    /**
     * A pattern in which '*' matches any sequence of characters, matched from the start of a text.
     *
     * <p>Not a regular expression: both the pattern and the text come from the crawled site, and backtracking over
     * several '.*' takes time that grows exponentially with their number. Here each part between the wildcards is
     * taken at its first occurrence, which leaves the most text for the parts after it, so no other choice ever
     * has to be tried.</p>
     */
    private static final class WildcardPattern {
        private final String[] parts;

        private final boolean endAnchored;

        private final boolean ignoreCase;

        private WildcardPattern(final String pattern, final boolean endAnchored, final boolean ignoreCase) {
            this.parts = (ignoreCase ? toAsciiLowerCase(pattern) : pattern).split("\\*", -1);
            this.endAnchored = endAnchored;
            this.ignoreCase = ignoreCase;
        }

        private boolean matches(final String text) {
            final String target = ignoreCase ? toAsciiLowerCase(text) : text;
            if (!target.startsWith(parts[0])) {
                return false;
            }
            final int last = parts.length - 1;
            int pos = parts[0].length();
            if (last == 0) {
                return !endAnchored || pos == target.length();
            }
            for (int i = 1; i < last; i++) {
                final int index = target.indexOf(parts[i], pos);
                if (index < 0) {
                    return false;
                }
                pos = index + parts[i].length();
            }
            if (endAnchored) {
                return target.length() - parts[last].length() >= pos && target.endsWith(parts[last]);
            }
            return target.indexOf(parts[last], pos) >= 0;
        }

        // Only ASCII letters, as Pattern.CASE_INSENSITIVE does
        private static String toAsciiLowerCase(final String value) {
            final char[] chars = value.toCharArray();
            for (int i = 0; i < chars.length; i++) {
                if (chars[i] >= 'A' && chars[i] <= 'Z') {
                    chars[i] += 'a' - 'A';
                }
            }
            return new String(chars);
        }
    }

    /**
     * Represents a path pattern used in robots.txt allow/disallow rules.
     * Supports wildcard (*) and end-of-path ($) matching according to RFC 9309.
     */
    public static class PathPattern implements Comparable<PathPattern> {
        /** The original path pattern string. */
        private final String pattern;

        /** The pattern for matching. */
        private final WildcardPattern wildcardPattern;

        /** The pattern for matching with unreserved percent-encoding decoded (null if same as wildcardPattern). */
        private final WildcardPattern decodedWildcardPattern;

        /** The same as {@link #wildcardPattern}, matching without regard to case. */
        private final WildcardPattern wildcardPatternIgnoreCase;

        /** The same as {@link #decodedWildcardPattern}, matching without regard to case. */
        private final WildcardPattern decodedWildcardPatternIgnoreCase;

        /** The priority length used for sorting (patterns without wildcards are prioritized by length). */
        private final int priorityLength;

        /**
         * Constructs a new PathPattern from the given robots.txt path pattern.
         * @param pattern the path pattern string from robots.txt (may contain * and $)
         */
        public PathPattern(final String pattern) {
            this.pattern = pattern;
            this.wildcardPattern = compilePattern(pattern, false);
            this.wildcardPatternIgnoreCase = compilePattern(pattern, true);
            // Decode only unreserved percent-encoded characters per RFC 9309
            final String decodedPattern = decodeUnreservedPercent(pattern);
            final boolean decoded = !decodedPattern.equals(pattern);
            this.decodedWildcardPattern = decoded ? compilePattern(decodedPattern, false) : null;
            this.decodedWildcardPatternIgnoreCase = decoded ? compilePattern(decodedPattern, true) : null;
            this.priorityLength = calculatePriorityLength(pattern);
        }

        /**
         * Compiles a robots.txt path pattern.
         * According to RFC 9309:
         * - '*' matches any sequence of characters (including the empty sequence)
         * - '$' at the end of the pattern matches the end of the URL path
         * - All other characters are matched literally
         *
         * <p>A pattern without '$' matches a prefix, so "/fish" matches "/fish", "/fishing" and "/fish/".</p>
         *
         * @param pattern the robots.txt path pattern
         * @param ignoreCase true to match without regard to case
         * @return the compiled pattern
         */
        private static WildcardPattern compilePattern(final String pattern, final boolean ignoreCase) {
            final boolean endAnchored = pattern.endsWith("$");
            return new WildcardPattern(endAnchored ? pattern.substring(0, pattern.length() - 1) : pattern, endAnchored, ignoreCase);
        }

        /**
         * Calculates the priority length for this pattern.
         * According to RFC 9309, the most specific rule is the one with the most octets in its path,
         * so every character of the pattern counts, including a wildcard and the end-of-path marker.
         *
         * @param pattern the path pattern
         * @return the priority length
         */
        private static int calculatePriorityLength(final String pattern) {
            return pattern.length();
        }

        /**
         * Checks if the given path matches this pattern.
         * Per RFC 9309, unreserved percent-encoded characters are decoded before matching.
         * Reserved characters (%2F, %3F, %23, %2A, %24, etc.) remain encoded.
         * @param path the path to check
         * @return true if the path matches, false otherwise
         */
        public boolean matches(final String path) {
            return matches(path, false);
        }

        /**
         * Checks if the given path matches this pattern, optionally without regard to case. RFC 9309 matches paths
         * case-sensitively; ignoring case is for a server that does not distinguish the case of a path.
         * @param path the path to check
         * @param ignoreCase true to match without regard to case
         * @return true if the path matches, false otherwise
         */
        public boolean matches(final String path, final boolean ignoreCase) {
            final WildcardPattern target = ignoreCase ? wildcardPatternIgnoreCase : wildcardPattern;
            final WildcardPattern decodedTarget = ignoreCase ? decodedWildcardPatternIgnoreCase : decodedWildcardPattern;
            // Normalize percent-encoding case in path (e.g., %2f -> %2F)
            final String normalizedPath = normalizePercentEncoding(path);
            if (target.matches(normalizedPath)) {
                return true;
            }
            // Try matching with unreserved-decoded path per RFC 9309
            final String decodedPath = decodeUnreservedPercent(normalizedPath);
            if (!decodedPath.equals(normalizedPath)) {
                if (target.matches(decodedPath)) {
                    return true;
                }
            }
            // Try matching with decoded pattern against both normalized and decoded path
            if (decodedTarget != null) {
                if (decodedTarget.matches(normalizedPath)) {
                    return true;
                }
                if (!decodedPath.equals(normalizedPath)) {
                    return decodedTarget.matches(decodedPath);
                }
            }
            return false;
        }

        /**
         * Normalizes percent-encoding case to uppercase (e.g., %2f -> %2F).
         * @param path the path to normalize
         * @return the normalized path
         */
        private static String normalizePercentEncoding(final String path) {
            if (path == null || path.indexOf('%') == -1) {
                return path;
            }
            final StringBuilder sb = new StringBuilder(path.length());
            for (int i = 0; i < path.length(); i++) {
                final char c = path.charAt(i);
                if (c == '%' && i + 2 < path.length()) {
                    final char hi = path.charAt(i + 1);
                    final char lo = path.charAt(i + 2);
                    if (Character.digit(hi, 16) != -1 && Character.digit(lo, 16) != -1) {
                        sb.append('%');
                        sb.append(Character.toUpperCase(hi));
                        sb.append(Character.toUpperCase(lo));
                        i += 2;
                        continue;
                    }
                }
                sb.append(c);
            }
            return sb.toString();
        }

        /**
         * Decodes only unreserved percent-encoded characters per RFC 3986/RFC 9309.
         * Unreserved characters: A-Z, a-z, 0-9, '-', '.', '_', '~'
         * Reserved characters (%2F, %3F, %23, %2A, %24, etc.) are NOT decoded
         * to preserve their semantic meaning in URI paths and robots.txt patterns.
         * @param path the path to decode
         * @return the decoded path with only unreserved characters decoded
         */
        private static String decodeUnreservedPercent(final String path) {
            if (path == null || path.indexOf('%') == -1) {
                return path;
            }
            final StringBuilder sb = new StringBuilder(path.length());
            for (int i = 0; i < path.length(); i++) {
                final char c = path.charAt(i);
                if (c == '%' && i + 2 < path.length()) {
                    final int hi = Character.digit(path.charAt(i + 1), 16);
                    final int lo = Character.digit(path.charAt(i + 2), 16);
                    if (hi != -1 && lo != -1) {
                        final int decoded = (hi << 4) | lo;
                        if (isUnreserved((char) decoded)) {
                            sb.append((char) decoded);
                            i += 2;
                            continue;
                        }
                        // Keep reserved characters encoded (normalize to uppercase)
                        sb.append('%');
                        sb.append(Character.toUpperCase(path.charAt(i + 1)));
                        sb.append(Character.toUpperCase(path.charAt(i + 2)));
                        i += 2;
                        continue;
                    }
                }
                sb.append(c);
            }
            return sb.toString();
        }

        /**
         * Checks if a character is an unreserved character per RFC 3986.
         * Unreserved = ALPHA / DIGIT / "-" / "." / "_" / "~"
         * @param c the character to check
         * @return true if unreserved
         */
        private static boolean isUnreserved(final char c) {
            return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-' || c == '.' || c == '_'
                    || c == '~';
        }

        /**
         * Gets the original pattern string.
         * @return the pattern string
         */
        public String getPattern() {
            return pattern;
        }

        /**
         * Gets the priority length of this pattern.
         * @return the priority length
         */
        public int getPriorityLength() {
            return priorityLength;
        }

        /**
         * Compares this pattern with another for priority ordering.
         * Longer patterns (higher priority length) come first.
         * @param other the other pattern to compare with
         * @return negative if this has higher priority, positive if other has higher priority
         */
        @Override
        public int compareTo(final PathPattern other) {
            // Higher priority length comes first (descending order)
            return Integer.compare(other.priorityLength, this.priorityLength);
        }

        @Override
        public String toString() {
            return "PathPattern{pattern='" + pattern + "', priorityLength=" + priorityLength + "}";
        }
    }

    /**
     * Represents a time of day in UT (GMT), as the extended robots exclusion proposal defines it for {@code Visit-time} and
     * {@code Request-rate}: {@code HH:MM-HH:MM} with both ends included ("between the times given"). It may cross midnight
     * ({@code 2300-0100}).
     */
    public static class TimeWindow {
        private static final long MILLIS_PER_MINUTE = 60_000L;

        private static final int MINUTES_PER_DAY = 24 * 60;

        private final int startMinute;

        private final int endMinute;

        /**
         * Constructs a time of day.
         * @param startMinute the start in minutes since 00:00 UTC, inclusive
         * @param endMinute the end in minutes since 00:00 UTC, inclusive; before the start if it crosses midnight
         */
        public TimeWindow(final int startMinute, final int endMinute) {
            this.startMinute = startMinute;
            this.endMinute = endMinute;
        }

        /**
         * Checks whether a time is in this time of day.
         * @param nowMillis the time in milliseconds since the epoch
         * @return true if the time of day (UTC) of the time is in the range
         */
        public boolean contains(final long nowMillis) {
            final int minute = (int) Math.floorMod(Math.floorDiv(nowMillis, MILLIS_PER_MINUTE), (long) MINUTES_PER_DAY);
            if (startMinute <= endMinute) {
                return minute >= startMinute && minute <= endMinute;
            }
            return minute >= startMinute || minute <= endMinute;
        }

        @Override
        public String toString() {
            return String.format("%02d:%02d-%02d:%02d", startMinute / 60, startMinute % 60, endMinute / 60, endMinute % 60);
        }
    }

    /**
     * Represents a {@code Request-rate} record: the interval between two requests, optionally only for a time of day.
     */
    public static class RequestRate {
        private final long intervalMillis;

        private final TimeWindow timeWindow;

        /**
         * Constructs a Request-rate that applies all day.
         * @param intervalMillis the interval between two requests in milliseconds
         */
        public RequestRate(final long intervalMillis) {
            this.intervalMillis = intervalMillis;
            this.timeWindow = null;
        }

        /**
         * Constructs a Request-rate that applies in a time of day.
         * @param intervalMillis the interval between two requests in milliseconds
         * @param startMinute the start of the time of day in minutes since 00:00 UTC, inclusive
         * @param endMinute the end of the time of day in minutes since 00:00 UTC, inclusive; before the start if it crosses midnight
         */
        public RequestRate(final long intervalMillis, final int startMinute, final int endMinute) {
            this.intervalMillis = intervalMillis;
            this.timeWindow = new TimeWindow(startMinute, endMinute);
        }

        /**
         * Constructs a Request-rate that applies in a time of day.
         * @param intervalMillis the interval between two requests in milliseconds
         * @param timeWindow the time of day
         */
        public RequestRate(final long intervalMillis, final TimeWindow timeWindow) {
            this.intervalMillis = intervalMillis;
            this.timeWindow = timeWindow;
        }

        /**
         * Gets the interval between two requests.
         * @return the interval in milliseconds
         */
        public long getIntervalMillis() {
            return intervalMillis;
        }

        /**
         * Checks whether this Request-rate applies at a time.
         * @param nowMillis the time in milliseconds since the epoch
         * @return true if it applies all day or the time of day (UTC) of the time is in its range
         */
        public boolean isActive(final long nowMillis) {
            return timeWindow == null || timeWindow.contains(nowMillis);
        }
    }

    /**
     * Represents a directive in a robots.txt file.
     * A directive consists of a user agent, crawl delay, allowed paths, and disallowed paths.
     */
    public static class Directive {
        /** The user agent string this directive applies to. */
        private final String userAgent;

        /** The crawl delay in milliseconds for this directive. */
        private long crawlDelayMillis;

        /** The Visit-time records of this directive: the crawler is asked to visit only in them. */
        private final List<TimeWindow> visitTimes = new ArrayList<>();

        /** The Request-rate records of this directive. */
        private final List<RequestRate> requestRates = new ArrayList<>();

        /** The list of allowed path patterns for this directive. */
        private final List<PathPattern> allowedPaths = new ArrayList<>();

        /** The list of disallowed path patterns for this directive. */
        private final List<PathPattern> disallowedPaths = new ArrayList<>();

        /**
         * Constructs a new Directive with the specified user agent.
         * @param userAgent the user agent string this directive applies to
         */
        public Directive(final String userAgent) {
            this.userAgent = userAgent;
        }

        /**
         * Sets the crawl delay for this directive.
         * @param crawlDelay the crawl delay in seconds
         */
        public void setCrawlDelay(final int crawlDelay) {
            this.crawlDelayMillis = crawlDelay * 1000L;
        }

        /**
         * Gets the crawl delay for this directive.
         * @return the crawl delay in seconds, rounded down and capped at {@link Integer#MAX_VALUE}
         */
        public int getCrawlDelay() {
            return (int) Math.min(crawlDelayMillis / 1000L, Integer.MAX_VALUE);
        }

        /**
         * Sets the crawl delay for this directive in milliseconds.
         * @param crawlDelayMillis the crawl delay in milliseconds
         */
        public void setCrawlDelayMillis(final long crawlDelayMillis) {
            this.crawlDelayMillis = crawlDelayMillis;
        }

        /**
         * Gets the crawl delay for this directive in milliseconds.
         * @return the crawl delay in milliseconds
         */
        public long getCrawlDelayMillis() {
            return crawlDelayMillis;
        }

        /**
         * Adds a Visit-time record. Records of one directive add up: the crawler may visit in any of them.
         * @param visitTime the time of day
         */
        public void addVisitTime(final TimeWindow visitTime) {
            visitTimes.add(visitTime);
        }

        /**
         * Gets the Visit-time records of this directive.
         * @return the records, in the order of the file
         */
        public List<TimeWindow> getVisitTimes() {
            return Collections.unmodifiableList(visitTimes);
        }

        /**
         * Checks whether the Visit-time records of this directive allow a visit at a time.
         * @param nowMillis the time in milliseconds since the epoch
         * @return true if there is no Visit-time record or the time is in one of them
         */
        public boolean isVisitAllowed(final long nowMillis) {
            if (visitTimes.isEmpty()) {
                return true;
            }
            for (final TimeWindow visitTime : visitTimes) {
                if (visitTime.contains(nowMillis)) {
                    return true;
                }
            }
            return false;
        }

        /**
         * Adds a Request-rate record. Records of one directive add up: at any time the slowest of the active ones applies.
         * @param requestRate the Request-rate
         */
        public void addRequestRate(final RequestRate requestRate) {
            requestRates.add(requestRate);
        }

        /**
         * Gets the Request-rate records of this directive.
         * @return the records, in the order of the file
         */
        public List<RequestRate> getRequestRates() {
            return Collections.unmodifiableList(requestRates);
        }

        /**
         * Gets the interval between two requests derived from the Request-rate records of this directive that are
         * active at a time. {@code Request-rate: 1/10} is 10000.
         * @param nowMillis the time in milliseconds since the epoch
         * @return the longest interval of the active records in milliseconds, 0 if none is active
         */
        public long getRequestRateMillis(final long nowMillis) {
            long interval = 0L;
            for (final RequestRate requestRate : requestRates) {
                if (requestRate.isActive(nowMillis)) {
                    interval = Math.max(interval, requestRate.getIntervalMillis());
                }
            }
            return interval;
        }

        /**
         * Gets the user agent for this directive.
         * @return the user agent string
         */
        public String getUserAgent() {
            return userAgent;
        }

        /**
         * Checks if the given path is allowed according to this directive.
         * According to RFC 9309:
         * 1. Find the longest matching pattern (by priority length)
         * 2. If both Allow and Disallow patterns match with the same length, Allow takes precedence
         * 3. If no pattern matches, the path is allowed by default
         *
         * @param path the path to check
         * @return true if the path is allowed, false otherwise
         */
        public boolean allows(final String path) {
            return allows(path, false);
        }

        /**
         * Checks if the given path is allowed according to this directive, optionally matching the rules without
         * regard to case. See {@link #allows(String)} for how the rules are applied.
         *
         * @param path the path to check
         * @param ignoreCase true to match the paths of the rules without regard to case
         * @return true if the path is allowed, false otherwise
         */
        public boolean allows(final String path, final boolean ignoreCase) {
            PathPattern longestAllowMatch = null;
            PathPattern longestDisallowMatch = null;

            // Find the longest matching Allow pattern
            for (final PathPattern allowPattern : allowedPaths) {
                if (allowPattern.matches(path, ignoreCase)) {
                    if (longestAllowMatch == null || allowPattern.getPriorityLength() > longestAllowMatch.getPriorityLength()) {
                        longestAllowMatch = allowPattern;
                    }
                }
            }

            // Find the longest matching Disallow pattern
            for (final PathPattern disallowPattern : disallowedPaths) {
                if (disallowPattern.matches(path, ignoreCase)) {
                    if (longestDisallowMatch == null || disallowPattern.getPriorityLength() > longestDisallowMatch.getPriorityLength()) {
                        longestDisallowMatch = disallowPattern;
                    }
                }
            }

            // Apply RFC 9309 priority rules
            if (longestAllowMatch == null && longestDisallowMatch == null) {
                // No matching rules, allow by default
                return true;
            } else if (longestAllowMatch != null && longestDisallowMatch == null) {
                // Only Allow matches
                return true;
            } else if (longestAllowMatch == null && longestDisallowMatch != null) {
                // Only Disallow matches
                return false;
            } else {
                // Both match - compare lengths
                final int allowLength = longestAllowMatch.getPriorityLength();
                final int disallowLength = longestDisallowMatch.getPriorityLength();

                if (allowLength > disallowLength) {
                    // Allow is more specific
                    return true;
                } else if (disallowLength > allowLength) {
                    // Disallow is more specific
                    return false;
                } else {
                    // Same length - Allow takes precedence (RFC 9309)
                    return true;
                }
            }
        }

        /**
         * Adds an allowed path pattern to this directive.
         * Supports wildcards (*) and end-of-path ($) according to RFC 9309.
         * @param path the path pattern to allow
         */
        public void addAllow(final String path) {
            final PathPattern pattern = new PathPattern(path);
            // Check if pattern already exists
            boolean exists = false;
            for (final PathPattern existing : allowedPaths) {
                if (existing.getPattern().equals(path)) {
                    exists = true;
                    break;
                }
            }
            if (!exists) {
                allowedPaths.add(pattern);
            }
        }

        /**
         * Adds a disallowed path pattern to this directive.
         * Supports wildcards (*) and end-of-path ($) according to RFC 9309.
         * @param path the path pattern to disallow
         */
        public void addDisallow(final String path) {
            final PathPattern pattern = new PathPattern(path);
            // Check if pattern already exists
            boolean exists = false;
            for (final PathPattern existing : disallowedPaths) {
                if (existing.getPattern().equals(path)) {
                    exists = true;
                    break;
                }
            }
            if (!exists) {
                disallowedPaths.add(pattern);
            }
        }

        /**
         * Gets all allowed path patterns for this directive.
         * @return an array of allowed path pattern strings
         */
        public String[] getAllows() {
            final String[] result = new String[allowedPaths.size()];
            for (int i = 0; i < allowedPaths.size(); i++) {
                result[i] = allowedPaths.get(i).getPattern();
            }
            return result;
        }

        /**
         * Gets all disallowed path patterns for this directive.
         * @return an array of disallowed path pattern strings
         */
        public String[] getDisallows() {
            final String[] result = new String[disallowedPaths.size()];
            for (int i = 0; i < disallowedPaths.size(); i++) {
                result[i] = disallowedPaths.get(i).getPattern();
            }
            return result;
        }
    }

    /**
     * Returns a string representation of this object.
     * @return A string representation.
     */
    @Override
    public String toString() {
        return "RobotsTxt [directives=" + directives + ", sitemapList=" + sitemapList + "]";
    }

}
