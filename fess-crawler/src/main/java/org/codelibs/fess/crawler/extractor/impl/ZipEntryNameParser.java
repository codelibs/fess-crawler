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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.tika.detect.EncodingDetector;
import org.apache.tika.detect.EncodingResult;
import org.apache.tika.exception.TikaException;
import org.apache.tika.io.TikaInputStream;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.metadata.TikaCoreProperties;
import org.apache.tika.ml.junkdetect.JunkDetector;
import org.apache.tika.parser.ParseContext;
import org.apache.tika.parser.ParserDecorator;
import org.apache.tika.parser.pkg.ZipParser;
import org.xml.sax.ContentHandler;
import org.xml.sax.SAXException;

/**
 * The ZIP parser of Tika, which judges the charset of the entry names from all the names of an archive.
 *
 * <p>A ZIP file does not record the charset of a name that has no UTF-8 flag, and {@link ZipParser}
 * detects it for each name on its own. The few bytes of a short name are too little for the statistical
 * detector: a Shift_JIS name of two kanji can be read as windows-1252 or windows-1251. This parser detects
 * the names together, and the detector of the parse context then answers that charset when ZipParser asks
 * about one of them.</p>
 */
class ZipEntryNameParser extends ParserDecorator {

    private static final long serialVersionUID = 1L;

    private static final Logger logger = LogManager.getLogger(ZipEntryNameParser.class);

    /** The names are repeated up to this size, because the detector judges a longer input better. */
    private static final int MIN_SAMPLE_SIZE = 32;

    /** The names beyond this size add nothing to the judgment. */
    private static final int MAX_SAMPLE_SIZE = 4096;

    private static final Charset WINDOWS_31J = Charset.forName("windows-31j");

    /** The legacy charsets of East Asia, which are tried against the name of the archive and the detected charset. */
    private static final List<Charset> CJK_CHARSETS =
            List.of(WINDOWS_31J, Charset.forName("GBK"), Charset.forName("x-windows-949"), Charset.forName("Big5"));

    /**
     * The answers of the detector that are taken as they are: Shift_JIS, GBK and CP949. A Big5 answer is compared
     * again on purpose, because a few bytes of GBK are often taken for Big5.
     */
    private static final Set<String> TRUSTED_CHARSET_NAMES = Set.of("windows-31j", "GB18030", "x-windows-949");

    /** A capital letter after a small one, or a Latin letter beside a Cyrillic one. */
    private static final Pattern UNNATURAL_WORD = Pattern.compile("\\p{Ll}\\p{Lu}|\\p{IsLatin}\\p{IsCyrillic}|\\p{IsCyrillic}\\p{IsLatin}");

    /**
     * A word of two or more parts, each a capital letter with two or more small ones. The quantifiers are possessive
     * because backtracking overflows the stack on a long name.
     */
    private static final Pattern CAMEL_CASE_WORD = Pattern.compile("(?<!\\p{L})(?:\\p{Lu}\\p{Ll}{2,}+){2,}+(?!\\p{L})");

    private static final Pattern LATIN_BESIDE_NON_ASCII = Pattern.compile("[A-Za-z]\\P{ASCII}|\\P{ASCII}[A-Za-z]");

    ZipEntryNameParser() {
        super(new ZipParser());
    }

    @Override
    public void parse(final TikaInputStream tis, final ContentHandler handler, final Metadata metadata, final ParseContext context)
            throws IOException, SAXException, TikaException {
        final EncodingDetector detector = context.get(EncodingDetector.class);
        final List<byte[]> names = detector == null ? Collections.emptyList() : readLegacyNames(tis);
        final Charset charset =
                names.isEmpty() ? null : detectCharset(names, metadata.get(TikaCoreProperties.RESOURCE_NAME_KEY), detector, context);
        if (charset == null) {
            super.parse(tis, handler, metadata, context);
            return;
        }
        if (logger.isDebugEnabled()) {
            logger.debug("Detected the charset of the entry names: charset={}, names={}", charset, names.size());
        }
        context.set(EncodingDetector.class, new NameEncodingDetector(detector, names, charset));
        try {
            super.parse(tis, handler, metadata, context);
        } finally {
            context.set(EncodingDetector.class, detector);
        }
    }

    /**
     * Returns the names that have a non-ASCII byte and whose charset is unknown.
     */
    private static List<byte[]> readLegacyNames(final TikaInputStream tis) {
        try {
            if (tis.getOpenContainer() instanceof final ZipFile zipFile) {
                return legacyNames(zipFile);
            }
            try (ZipFile zipFile = ZipFile.builder().setSeekableByteChannel(tis.getSeekableByteChannel()).get()) {
                return legacyNames(zipFile);
            }
        } catch (final IOException | RuntimeException e) {
            // a broken archive: ZipParser reads what it can of it
            logger.debug("Failed to read the entry names of a ZIP file.", e);
            return Collections.emptyList();
        }
    }

    /**
     * Returns no name when all of them are valid UTF-8, which some tools write without the flag. Beside other names, a
     * valid UTF-8 name of two-byte characters only is taken as legacy, because two bytes of GBK often read as one.
     */
    private static List<byte[]> legacyNames(final ZipFile zipFile) {
        final List<byte[]> names = new ArrayList<>();
        boolean legacy = false;
        for (final ZipArchiveEntry entry : Collections.list(zipFile.getEntries())) {
            // NAME is a name without the UTF-8 flag and without the UTF-8 extra field
            if (entry.getNameSource() == ZipArchiveEntry.NameSource.NAME) {
                final byte[] name = entry.getRawName();
                if (hasHighByte(name, 0)) {
                    if (decode(name, StandardCharsets.UTF_8) == null) {
                        legacy = true;
                        names.add(name);
                    } else if (!hasLongSequence(name)) {
                        names.add(name);
                    }
                }
            }
        }
        return legacy ? names : Collections.emptyList();
    }

    /** Returns whether a UTF-8 text has a character of three bytes or more. */
    private static boolean hasLongSequence(final byte[] utf8) {
        for (final byte b : utf8) {
            if ((b & 0xff) >= 0xe0) {
                return true;
            }
        }
        return false;
    }

    private static Charset detectCharset(final List<byte[]> names, final String resourceName, final EncodingDetector detector,
            final ParseContext context) throws IOException {
        // a name that is valid UTF-8 as well may be UTF-8, so it does not take part in the judgment
        final Set<String> parts = nameParts(names.stream().filter(name -> decode(name, StandardCharsets.UTF_8) == null).toList());
        final Charset charset = charsetOfArchiveName(parts, resourceName);
        if (charset != null) {
            return charset;
        }
        final byte[] sample = sample(parts);
        try (TikaInputStream tis = TikaInputStream.get(sample)) {
            final List<EncodingResult> results = detector.detect(tis, new Metadata(), context);
            final Charset detected = results.isEmpty() ? null : results.get(0).getDecodeAs();
            final Charset best = checkEastAsian(detected, sample);
            return best == detected && isMisreadKanji(detected, sample, parts) ? WINDOWS_31J : best;
        }
    }

    /**
     * Returns whether the detected charset reads Shift_JIS kanji as letters. The detector answers Mac Roman, Mac
     * Cyrillic or CP866 for some names of a few kanji, and the text quality model prefers those letters. A Cyrillic
     * answer is kept when its words are written as usual, CamelCase included, because a word such as Мост is two
     * kanji as well.
     */
    private static boolean isMisreadKanji(final Charset detected, final byte[] sample, final Set<String> parts) {
        if (detected == null) {
            return false;
        }
        final boolean doubtful = switch (detected.name()) {
        case "x-MacRoman" -> true;
        case "x-MacCyrillic", "IBM866" -> UNNATURAL_WORD.matcher(CAMEL_CASE_WORD.matcher(new String(sample, detected)).replaceAll(""))
                .find();
        default -> false;
        };
        return doubtful && parts.stream().allMatch(part -> isKanjiName(toBytes(part)));
    }

    /**
     * Returns whether the name has two or more kanji of JIS X 0208, no other non-ASCII character and no Latin letter
     * beside them. An accented Latin word read as Shift_JIS often keeps such a letter, as Brûlée does.
     */
    private static boolean isKanjiName(final byte[] name) {
        final String text = decode(name, WINDOWS_31J);
        if (text == null || LATIN_BESIDE_NON_ASCII.matcher(text).find()) {
            return false;
        }
        final CharsetEncoder jisX0208 = Charset.forName("x-JIS0208").newEncoder();
        final String others = text.replaceAll("\\p{ASCII}", "");
        return others.length() >= 2 && others.chars()
                .allMatch(c -> Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN && jisX0208.canEncode((char) c));
    }

    /**
     * The charset detector can take a few bytes of East Asian text for another charset. Unless its answer is trusted, the
     * text quality model of Tika compares its decode with the ones of the East Asian charsets.
     */
    private static Charset checkEastAsian(final Charset detected, final byte[] sample) throws IOException {
        if (detected != null && TRUSTED_CHARSET_NAMES.contains(detected.name())) {
            return detected;
        }
        final JunkDetector junkDetector = JunkDetector.loadFromClasspath();
        Charset best = detected;
        String bestText = detected == null ? null : new String(sample, detected);
        for (final Charset charset : CJK_CHARSETS) {
            final String text = decode(sample, charset);
            if (text != null && (bestText == null || "B".equals(junkDetector.compare("A", bestText, "B", text).winner()))) {
                best = charset;
                bestText = text;
            }
        }
        return best;
    }

    /**
     * Returns the distinct directory and file names that have a non-ASCII byte, without their extensions. A slash and a
     * dot are never the second byte of a character of the East Asian charsets, so the bytes can be cut at them.
     */
    private static Set<String> nameParts(final List<byte[]> names) {
        final Set<String> parts = new LinkedHashSet<>();
        for (final byte[] name : names) {
            int from = 0;
            for (int i = 0; i <= name.length; i++) {
                if (i == name.length || name[i] == '/') {
                    final byte[] part = stripExtension(Arrays.copyOfRange(name, from, i));
                    if (hasHighByte(part, 0)) {
                        parts.add(toKey(part));
                    }
                    from = i + 1;
                }
            }
        }
        return parts;
    }

    private static byte[] stripExtension(final byte[] name) {
        for (int i = name.length - 1; i > 0; i--) {
            if (name[i] == '.') {
                // "1.<kanji>" is a numbered name, not an extension
                return hasHighByte(name, i) ? name : Arrays.copyOf(name, i);
            }
        }
        return name;
    }

    /**
     * Returns the charset that reads one of the parts as the name of the archive without its extension, or null. A file
     * that is compressed on its own gives the archive its name, and such an archive can have too few bytes to detect.
     */
    private static Charset charsetOfArchiveName(final Set<String> parts, final String resourceName) {
        if (resourceName == null) {
            return null;
        }
        String name = resourceName.substring(resourceName.lastIndexOf('/') + 1);
        final int dot = name.lastIndexOf('.');
        if (dot > 0) {
            name = name.substring(0, dot);
        }
        name = Normalizer.normalize(name, Normalizer.Form.NFC);
        for (final Charset charset : CJK_CHARSETS) {
            for (final String part : parts) {
                if (name.equals(decode(toBytes(part), charset))) {
                    return charset;
                }
            }
        }
        return null;
    }

    private static byte[] sample(final Set<String> parts) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        do {
            for (final String part : parts) {
                if (out.size() >= MAX_SAMPLE_SIZE) {
                    break;
                }
                out.writeBytes(toBytes(part));
                out.write('\n');
            }
        } while (out.size() < MIN_SAMPLE_SIZE && !parts.isEmpty());
        return out.toByteArray();
    }

    /** The bytes as a map key. A String is comparable, so names with the same hash code stay cheap to look up. */
    private static String toKey(final byte[] bytes) {
        return new String(bytes, StandardCharsets.ISO_8859_1);
    }

    private static byte[] toBytes(final String key) {
        return key.getBytes(StandardCharsets.ISO_8859_1);
    }

    private static boolean hasHighByte(final byte[] bytes, final int from) {
        for (int i = from; i < bytes.length; i++) {
            if (bytes[i] < 0) {
                return true;
            }
        }
        return false;
    }

    /** Returns the text, or null when the bytes are not valid in the charset. */
    private static String decode(final byte[] bytes, final Charset charset) {
        try {
            return charset.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        } catch (final CharacterCodingException e) {
            return null;
        }
    }

    /**
     * Answers the charset of the archive for its names that are valid in it, and asks the other detector about the rest.
     */
    private static final class NameEncodingDetector implements EncodingDetector {

        private static final long serialVersionUID = 1L;

        private final EncodingDetector delegate;

        private final Set<String> names = new LinkedHashSet<>();

        private final Charset charset;

        /** One byte more than the longest name, to tell a name from a longer text that starts with it. */
        private final int probeSize;

        NameEncodingDetector(final EncodingDetector delegate, final List<byte[]> names, final Charset charset) {
            this.delegate = delegate;
            this.charset = charset;
            int maxLength = 0;
            for (final byte[] name : names) {
                // beside other charsets than GBK, a valid UTF-8 name is left to the other detector
                if (decode(name, charset) != null && (charset.name().startsWith("GB") || decode(name, StandardCharsets.UTF_8) == null)) {
                    this.names.add(toKey(name));
                    maxLength = Math.max(maxLength, name.length);
                }
            }
            probeSize = maxLength + 1;
        }

        @Override
        public List<EncodingResult> detect(final TikaInputStream tis, final Metadata metadata, final ParseContext context)
                throws IOException {
            tis.mark(probeSize);
            final byte[] probe;
            try {
                probe = tis.readNBytes(probeSize);
            } finally {
                tis.reset();
            }
            if (names.contains(toKey(probe))) {
                return List.of(new EncodingResult(charset, 1.0f));
            }
            return delegate.detect(tis, metadata, context);
        }
    }
}
