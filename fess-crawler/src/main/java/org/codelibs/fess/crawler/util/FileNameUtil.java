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
package org.codelibs.fess.crawler.util;

import java.io.ByteArrayOutputStream;
import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

import org.apache.hc.core5.http.HeaderElement;
import org.apache.hc.core5.http.NameValuePair;
import org.apache.hc.core5.http.message.BasicHeaderValueParser;
import org.apache.hc.core5.http.message.ParserCursor;
import org.codelibs.core.lang.StringUtil;

/**
 * Utility class for the file name of a crawled resource.
 */
public final class FileNameUtil {

    /**
     * The longest {@code filename} or {@code filename*} parameter that is read, in characters. The header comes from
     * the crawled site, so a longer value is not parsed and counts as declaring no name. The limit has room for the
     * longest name on NTFS, 255 UTF-16 units, which is 9 characters per unit when it is percent-encoded in UTF-8.
     */
    private static final int MAX_PARAMETER_LENGTH = 4096;

    private static final Pattern PERCENT_ESCAPE = Pattern.compile("%[0-9a-fA-F]{2}");

    /**
     * The value of {@code filename*} in UTF-8, as RFC 8187 writes it. Some characters that it wants encoded,
     * such as parentheses, are often left as they are, so any visible ASCII character is accepted. The
     * quantifier is possessive, because java.util.regex calls itself once for each repetition of a group
     * with alternatives, and a long value would overflow the stack. Nothing is lost, as a percent sign can
     * start only the first alternative.
     */
    private static final Pattern EXTENDED_VALUE = Pattern.compile("(?i)UTF-8'[a-z0-9-]*'((?:%[0-9a-f]{2}|[\\x21-\\x7e&&[^%]])++)");

    /**
     * The characters that Windows-1252 has for the bytes 0x80 to 0x9F. The bytes it leaves undefined are
     * read as the control characters of the same code, so they have a placeholder here.
     */
    private static final String WINDOWS_1252_CHARS = "\u20AC\0\u201A\u0192\u201E\u2026\u2020\u2021\u02C6\u2030\u0160\u2039\u0152\0\u017D\0"
            + "\0\u2018\u2019\u201C\u201D\u2022\u2013\u2014\u02DC\u2122\u0161\u203A\u0153\0\u017E\u0178";

    private FileNameUtil() {
        // nothing
    }

    /**
     * Returns the file name that a Content-Disposition header declares, without directories. The
     * {@code filename*} parameter is preferred to {@code filename}. A name in {@code filename} that is not
     * ASCII is read as UTF-8, and a percent-encoded one is decoded as UTF-8. A name that is empty, is
     * {@code .} or {@code ..}, or holds a control character, U+FFFD or a bidirectional embedding, override or
     * isolate control (U+202A to U+202E, U+2066 to U+2069) is not taken, so {@code filename} is used when
     * {@code filename*} is such a name.
     *
     * @param headerValue the header value as the HTTP client returns it
     * @return the file name, or null if the header declares none that can be read
     */
    public static String getFileNameFromContentDisposition(final String headerValue) {
        if (StringUtil.isBlank(headerValue)) {
            return null;
        }
        final HeaderElement[] elements =
                BasicHeaderValueParser.INSTANCE.parseElements(headerValue, new ParserCursor(0, headerValue.length()));
        // more elements: a comma in an unquoted name; a value: the header does not start with a disposition type
        if (elements.length != 1 || elements[0].getValue() != null) {
            return null;
        }
        final String extendedName = getExtendedFileName(getParameterValue(elements[0], "filename*"));
        if (extendedName != null) {
            return extendedName;
        }
        final String parameter = getParameterValue(elements[0], "filename");
        if (parameter == null) {
            return null;
        }
        final String value = restoreUtf8(parameter);
        // RFC 2047 encoded words are not allowed in a header parameter, so they are not decoded
        if (value == null || value.startsWith("=?") && value.endsWith("?=")) {
            return null;
        }
        return toFileName(PERCENT_ESCAPE.matcher(value).find() ? percentDecode(value) : value);
    }

    /**
     * Returns the file name of an HTTP URL: the last segment of the URL without the query and the fragment,
     * after percent decoding.
     * <p>
     * The percent-encoded bytes are read as the first charset that reads all of them. If none does, such as
     * when the bytes are in a charset that is not given, they are left as they are, instead of being replaced
     * with U+FFFD, which loses them.
     * </p>
     *
     * @param url the URL
     * @param encodings the charsets of the percent-encoded bytes, in the order they are tried. A blank one is skipped.
     * @return the file name, or null if the URL ends with a slash
     */
    public static String getFileNameFromUrl(final String url, final String... encodings) {
        if (StringUtil.isBlank(url)) {
            return null;
        }
        String value = url;
        int index = value.lastIndexOf('?');
        if (index >= 0) {
            value = value.substring(0, index);
        }
        index = value.lastIndexOf('#');
        if (index >= 0) {
            value = value.substring(0, index);
        }
        for (final String encoding : encodings) {
            if (StringUtil.isBlank(encoding)) {
                continue;
            }
            try {
                final String decoded = URLDecoder.decode(value, encoding);
                // URLDecoder replaces the bytes that the charset cannot read with U+FFFD
                if (decoded.indexOf('\uFFFD') < 0) {
                    return getFileNameFromPath(decoded);
                }
            } catch (final Exception e) {
                // the charset is not supported, or the URL has an invalid escape
            }
        }
        return getFileNameFromPath(value);
    }

    /**
     * Returns the part of a path after the last slash. The path is not decoded.
     *
     * @param path the path, such as a key of an object storage
     * @return the file name, or null if the path ends with a slash
     */
    public static String getFileNameFromPath(final String path) {
        if (path == null) {
            return null;
        }
        final String name = path.substring(path.lastIndexOf('/') + 1);
        return name.isEmpty() ? null : name;
    }

    /**
     * Returns the value of a parameter, or null if there is none or it is too long to be read.
     */
    private static String getParameterValue(final HeaderElement element, final String name) {
        final NameValuePair parameter = element.getParameterByName(name);
        final String value = parameter != null ? parameter.getValue() : null;
        return value != null && value.length() <= MAX_PARAMETER_LENGTH ? value : null;
    }

    private static String getExtendedFileName(final String value) {
        if (value == null) {
            return null;
        }
        final var matcher = EXTENDED_VALUE.matcher(value);
        return matcher.matches() ? toFileName(percentDecode(matcher.group(1))) : null;
    }

    /**
     * Restores a UTF-8 name that was read as ISO-8859-1 or Windows-1252.
     */
    private static String restoreUtf8(final String value) {
        if (value.chars().allMatch(c -> c < 0x80)) {
            return value;
        }
        final byte[] bytes = new byte[value.length()];
        for (int i = 0; i < bytes.length; i++) {
            final char c = value.charAt(i);
            if (c <= 0xff) {
                bytes[i] = (byte) c;
            } else {
                final int index = WINDOWS_1252_CHARS.indexOf(c);
                if (index < 0) {
                    // the client has already decoded the value
                    return value;
                }
                bytes[i] = (byte) (0x80 + index);
            }
        }
        return decodeUtf8(bytes);
    }

    private static String percentDecode(final String value) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final var matcher = PERCENT_ESCAPE.matcher(value);
        int start = 0;
        while (matcher.find()) {
            out.writeBytes(value.substring(start, matcher.start()).getBytes(StandardCharsets.UTF_8));
            out.write(Integer.parseInt(value, matcher.start() + 1, matcher.end(), 16));
            start = matcher.end();
        }
        out.writeBytes(value.substring(start).getBytes(StandardCharsets.UTF_8));
        return decodeUtf8(out.toByteArray());
    }

    private static String decodeUtf8(final byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        } catch (final CharacterCodingException e) {
            return null;
        }
    }

    private static String toFileName(final String value) {
        if (value == null) {
            return null;
        }
        final String name = value.substring(Math.max(value.lastIndexOf('/'), value.lastIndexOf('\\')) + 1).strip();
        if (name.isEmpty() || ".".equals(name) || "..".equals(name) || name.chars().anyMatch(FileNameUtil::isInvalidCharacter)) {
            return null;
        }
        return name;
    }

    /**
     * Tells a character that a file name must not hold: a control character, U+FFFD that stands for bytes
     * that could not be decoded, or a bidirectional embedding, override or isolate control (U+202A to U+202E
     * and U+2066 to U+2069) that makes the name look like another one. The marks U+200E, U+200F and U+061C
     * are allowed, as names in Arabic and Hebrew hold them.
     */
    private static boolean isInvalidCharacter(final int c) {
        return Character.isISOControl(c) || c == 0xfffd || c >= 0x202a && c <= 0x202e || c >= 0x2066 && c <= 0x2069;
    }
}
