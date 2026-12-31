/*
 * Copyright 2026 SwingPilot contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.dbuedenbender.swingpilot;

import java.awt.Component;
import java.io.IOException;
import java.io.StringReader;
import java.util.List;
import javax.swing.JComponent;
import javax.swing.text.JTextComponent;
import javax.swing.text.MutableAttributeSet;
import javax.swing.text.View;
import javax.swing.text.html.HTML;
import javax.swing.text.html.HTMLEditorKit;
import javax.swing.text.html.parser.ParserDelegator;

/**
 * Captions as the user reads them. Swing renders a caption that starts with {@code <html>} as HTML, so
 * {@code "<html><b>Save</b> all</html>"} reads "Save all". The text comes from the parser Swing itself renders
 * with, so entities, comments and broken markup give what is on screen. Comparisons accept the raw text too.
 */
final class VisibleText {

    private VisibleText() {
    }

    /** The same rule as {@code BasicHTML.isHTMLString}: {@code <html>} in any case, at the very beginning. */
    static boolean isHtml(String text) {
        return text != null && text.regionMatches(true, 0, "<html>", 0, 6);
    }

    /** Visible text of an HTML caption on one line, blanks collapsed; any other text is returned as it is. */
    static String of(String text) {
        if (!isHtml(text)) {
            return text;
        }
        Reader reader = new Reader();
        try {
            new ParserDelegator().parse(new StringReader(text), reader, true);
        } catch (IOException e) {
            return text;
        } catch (RuntimeException e) {
            // markup the parser cannot digest: Swing shows nothing useful either, the raw text remains comparable
            return text;
        }
        return collapse(reader.text.toString()).trim();
    }

    /** Exact (ignoring blanks at both ends) or partial match of a caption: its raw text or what the user sees. */
    static boolean matches(String caption, String value, boolean contains) {
        if (Selectors.matchesText(caption, value, contains)) {
            return true;
        }
        return isHtml(caption) && Selectors.matchesText(of(caption), collapse(value), contains);
    }

    /**
     * Like {@link #matches(String, String, boolean)} for a text of {@code c}. Text components show their content
     * literally, and so does a component with the client property {@code html.disable}, unless its text was
     * already rendered when the property was set.
     */
    static boolean matches(Component c, String caption, String value, boolean contains) {
        return rendersHtml(c) ? matches(caption, value, contains) : Selectors.matchesText(caption, value, contains);
    }

    /** {@link #of(String)} for a text of {@code c}. */
    static String of(Component c, String text) {
        return rendersHtml(c) ? of(text) : text;
    }

    private static boolean rendersHtml(Component c) {
        if (c instanceof JTextComponent || !(c instanceof JComponent)) {
            return false;
        }
        JComponent jc = (JComponent) c;
        return !Boolean.TRUE.equals(jc.getClientProperty("html.disable")) || jc.getClientProperty("html") instanceof View;
    }

    /** Index of the caption equal to {@code value}, else of the first one that reads like it; -1 without one. */
    static int indexOf(List<String> captions, String value) {
        int raw = captions.indexOf(value);
        for (int i = 0; raw < 0 && value != null && i < captions.size(); i++) {
            if (isHtml(captions.get(i)) && matches(captions.get(i), value, false)) {
                return i;
            }
        }
        return raw;
    }

    /** Runs of blanks, line breaks, control characters and non-breaking spaces become one blank. */
    private static String collapse(String text) {
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (!Character.isWhitespace(ch) && !Character.isSpaceChar(ch) && !Character.isISOControl(ch)) {
                sb.append(ch);
            } else if (sb.length() == 0 || sb.charAt(sb.length() - 1) != ' ') {
                sb.append(' ');
            }
        }
        return sb.toString();
    }

    /** Collects the text; tags that start a new line or cell separate words. */
    private static final class Reader extends HTMLEditorKit.ParserCallback {

        final StringBuilder text = new StringBuilder();
        private int hidden;

        @Override
        public void handleText(char[] data, int pos) {
            if (hidden == 0) {
                text.append(data);
            }
        }

        @Override
        public void handleStartTag(HTML.Tag tag, MutableAttributeSet attributes, int pos) {
            separate(tag);
            if (hides(tag)) {
                hidden++;
            }
        }

        @Override
        public void handleEndTag(HTML.Tag tag, int pos) {
            separate(tag);
            if (hides(tag) && hidden > 0) {
                hidden--;
            }
        }

        @Override
        public void handleSimpleTag(HTML.Tag tag, MutableAttributeSet attributes, int pos) {
            separate(tag);
        }

        private void separate(HTML.Tag tag) {
            if (tag.breaksFlow()) {
                text.append(' ');
            }
        }

        private static boolean hides(HTML.Tag tag) {
            return tag == HTML.Tag.TITLE || tag == HTML.Tag.STYLE || tag == HTML.Tag.SCRIPT
                    || tag == HTML.Tag.TEXTAREA || tag == HTML.Tag.SELECT;
        }
    }
}
