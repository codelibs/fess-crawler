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

import java.io.IOException;
import java.util.regex.Pattern;

import org.apache.tika.exception.TikaException;
import org.apache.tika.io.TikaInputStream;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.metadata.TikaCoreProperties;
import org.apache.tika.parser.ParseContext;
import org.apache.tika.parser.feed.FeedParser;
import org.apache.tika.sax.XHTMLContentHandler;
import org.xml.sax.ContentHandler;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;

import com.rometools.rome.feed.synd.SyndContent;
import com.rometools.rome.feed.synd.SyndEntry;
import com.rometools.rome.feed.synd.SyndFeed;
import com.rometools.rome.io.FeedException;
import com.rometools.rome.io.ParsingFeedException;
import com.rometools.rome.io.SyndFeedInput;

/**
 * Parser for RSS and Atom feeds that keeps the entries without a link.
 * <p>
 * {@link FeedParser} writes an entry only if it has a link, so the title and the description of any other entry are
 * lost, although neither format requires every entry to have one (an RSS 2.0 item needs only a title or a
 * description). This parser writes the same output as {@link FeedParser}, and writes the entries without a link as
 * well, without the anchor. Register it in place of {@link FeedParser}.
 * </p>
 * <p>
 * A document type declaration is refused, so that no entity or external subset is resolved. A document that cannot be
 * parsed as a feed is reported with a {@link SAXException} as the cause, for which {@link TikaExtractor} reads the
 * document as plain XML text.
 * </p>
 */
public class AllEntriesFeedParser extends FeedParser {

    private static final long serialVersionUID = 1L;

    private static final Pattern TAG_PATTERN = Pattern.compile("<[^>]*>");

    /**
     * Creates a new feed parser.
     */
    public AllEntriesFeedParser() {
        super();
    }

    @Override
    public void parse(final TikaInputStream stream, final ContentHandler handler, final Metadata metadata, final ParseContext context)
            throws IOException, SAXException, TikaException {
        stream.setCloseShield();
        try {
            final SyndFeedInput input = new SyndFeedInput();
            input.setAllowDoctypes(false);
            final SyndFeed feed = input.build(new InputSource(stream));

            final String title = stripTags(feed.getTitleEx());
            final String description = stripTags(feed.getDescriptionEx());

            metadata.set(TikaCoreProperties.TITLE, title);
            metadata.set(TikaCoreProperties.DESCRIPTION, description);

            final XHTMLContentHandler xhtml = new XHTMLContentHandler(handler, metadata, context);
            xhtml.startDocument();
            xhtml.element("h1", title);
            xhtml.element("p", description);
            xhtml.startElement("ul");
            for (final SyndEntry entry : feed.getEntries()) {
                writeEntry(xhtml, entry);
            }
            xhtml.endElement("ul");
            xhtml.endDocument();
        } catch (final ParsingFeedException e) {
            // TikaExtractor reads the document as plain XML text only if the cause is a SAXException
            throw new TikaException("RSS parse error", new SAXException("Invalid feed", e));
        } catch (final FeedException e) {
            throw new TikaException("RSS parse error", e);
        } finally {
            stream.removeCloseShield();
        }
    }

    private void writeEntry(final XHTMLContentHandler xhtml, final SyndEntry entry) throws SAXException {
        final String link = entry.getLink();
        xhtml.startElement("li");
        if (link != null) {
            xhtml.startElement("a", "href", link);
        }
        xhtml.characters(stripTags(entry.getTitleEx()));
        if (link != null) {
            xhtml.endElement("a");
        }
        final SyndContent content = entry.getDescription();
        if (content != null) {
            xhtml.newline();
            xhtml.characters(stripTags(content));
        }
        xhtml.endElement("li");
    }

    private static String stripTags(final SyndContent content) {
        if (content == null || content.getValue() == null) {
            return "";
        }
        return TAG_PATTERN.matcher(content.getValue()).replaceAll("").trim();
    }
}
