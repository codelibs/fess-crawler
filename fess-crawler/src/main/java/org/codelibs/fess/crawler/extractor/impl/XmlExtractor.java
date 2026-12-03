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

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Extracts text content from XML documents.
 */
public class XmlExtractor extends AbstractXmlExtractor {

    /** Pattern for an attribute of a tag: its name and its value. */
    private static final Pattern XML_ATTRIBUTE_PATTERN = Pattern.compile("\\s([^\\s=]+)=\"([^\"]*)\"");

    /** Pattern for the end of an element that is immediately followed by the start of another one. */
    private static final Pattern ADJACENT_ELEMENTS_PATTERN = Pattern.compile("(</[^<>]*>|<[^<>]*/>)(?=<[^/!?])");

    /**
     * Creates a new XmlExtractor instance.
     */
    public XmlExtractor() {
        super();
    }

    /**
     * Pattern for XML encoding.
     */
    protected Pattern xmlEncodingPattern =
            Pattern.compile("<\\?xml.*encoding\\s*=\\s*['\"]([\\w\\d\\-_]*)['\"]\\s*\\?>", Pattern.MULTILINE | Pattern.CASE_INSENSITIVE);

    /**
     * Pattern for XML tags.
     */
    protected Pattern xmlTagPattern = Pattern.compile("<[^>]+>");

    /**
     * Returns the encoding pattern.
     * @return The encoding pattern.
     */
    @Override
    protected Pattern getEncodingPattern() {
        return xmlEncodingPattern;
    }

    /**
     * Returns the precompiled {@link Pattern} used to match XML tags within the content.
     * This pattern is utilized by the extractor to identify and process XML elements.
     *
     * @return the {@link Pattern} instance for XML tag matching
     */
    @Override
    protected Pattern getTagPattern() {
        return xmlTagPattern;
    }

    @Override
    protected String extractString(final String content) {
        // The text of a CDATA section is content. Left in place, its opening marker would be read as the start of a
        // tag and the text up to the next '>' would be removed with it.
        final String text = content.replace("<![CDATA[", " ").replace("]]>", " ");
        // Only where one element ends and another starts is a space added: a tag within a line of text, such as an
        // emphasis in an XHTML paragraph, can sit inside a word.
        return super.extractString(ADJACENT_ELEMENTS_PATTERN.matcher(text).replaceAll("$1 "));
    }

    /**
     * Returns the text that takes the place of a tag in the extracted content: the attribute values of the tag,
     * surrounded by spaces. Namespace declarations, schema locations, the XML declaration and processing
     * instructions are markup rather than text and are dropped.
     * @param tag The tag.
     * @return The replacement of the tag.
     */
    @Override
    protected String replaceTag(final String tag) {
        final StringBuilder buf = new StringBuilder(100);
        if (!tag.startsWith("<?")) {
            final Matcher matcher = XML_ATTRIBUTE_PATTERN.matcher(tag);
            while (matcher.find()) {
                if (!isNamespaceAttribute(matcher.group(1))) {
                    buf.append(' ').append(matcher.group(2));
                }
            }
        }
        return buf.length() == 0 ? "" : buf.append(' ').toString();
    }

    private boolean isNamespaceAttribute(final String name) {
        return "xmlns".equals(name) || name.startsWith("xmlns:") || "xsi:schemaLocation".equals(name)
                || "xsi:noNamespaceSchemaLocation".equals(name);
    }

    /**
     * Returns the XML encoding pattern.
     * @return The XML encoding pattern.
     */
    public Pattern getXmlEncodingPattern() {
        return xmlEncodingPattern;
    }

    /**
     * Sets the XML encoding pattern.
     * @param metaCharsetPattern The XML encoding pattern.
     */
    public void setXmlEncodingPattern(final Pattern metaCharsetPattern) {
        xmlEncodingPattern = metaCharsetPattern;
    }

    /**
     * Returns the XML tag pattern.
     * @return The XML tag pattern.
     */
    public Pattern getXmlTagPattern() {
        return xmlTagPattern;
    }

    /**
     * Sets the XML tag pattern.
     * @param htmlTagPattern The XML tag pattern.
     */
    public void setXmlTagPattern(final Pattern htmlTagPattern) {
        xmlTagPattern = htmlTagPattern;
    }
}
