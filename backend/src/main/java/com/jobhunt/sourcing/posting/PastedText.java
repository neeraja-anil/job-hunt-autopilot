package com.jobhunt.sourcing.posting;

import java.util.Locale;
import java.util.regex.Pattern;

import com.jobhunt.sourcing.source.HtmlText;

/**
 * Pasted text: a description stored as plain text, and the identity form of a text-only paste (AD-17).
 * <ul>
 * <li>A description that has HTML tags (copied as HTML) is turned into plain text by {@link HtmlText}; any other is
 * plain text already. Either way spaces and tabs collapse to one space, lines are stripped, and at most one blank line
 * separates paragraphs.</li>
 * <li>Its identity is that text lower-cased with every run of whitespace, line breaks included, one space: re-pasting
 * the same description with different line breaks or spacing is the same job.</li>
 * </ul>
 */
final class PastedText {

	/** A tag of common HTML elements: plain text such as "C++ < Java" or "List<String>" is not HTML. */
	private static final Pattern HTML_TAG = Pattern.compile("(?i)</?(?:p|br|div|span|li|ul|ol|b|i|u|em|strong|a|h[1-6]"
			+ "|table|tbody|thead|tr|td|th|section|article|header|footer|blockquote|pre|hr|dl|dt|dd|font|img|small"
			+ "|sup|sub|code|main|nav|aside|figure|figcaption|address|meta|style|script|body|html|head)(?:\\s[^<>]*)?/?>");

	/** Spaces other than line breaks, Unicode ones included. */
	private static final Pattern SPACES = Pattern.compile("[\\h\\x0B\\f]+");

	private PastedText() {
	}

	/** Whether the text has HTML tags. */
	static boolean looksLikeHtml(String text) {
		return HTML_TAG.matcher(text).find();
	}

	/** The description as stored: plain text, whitespace normalized; {@code null} when it has no text. */
	static String description(String pasted) {
		if (pasted == null || pasted.isBlank()) {
			return null;
		}
		String text = looksLikeHtml(pasted) ? HtmlText.toText(pasted) : pasted;
		if (text == null) {
			return null;
		}
		StringBuilder out = new StringBuilder();
		int blankLines = 0;
		for (String line : text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1)) {
			String collapsed = SPACES.matcher(line).replaceAll(" ").strip();
			if (collapsed.isEmpty()) {
				blankLines++;
				continue;
			}
			if (!out.isEmpty()) {
				out.append(blankLines > 0 ? "\n\n" : "\n");
			}
			out.append(collapsed);
			blankLines = 0;
		}
		return out.isEmpty() ? null : out.toString();
	}

	/** A field such as a title: whitespace collapsed to one space and stripped; {@code null} when blank. */
	static String field(String pasted) {
		if (pasted == null) {
			return null;
		}
		String collapsed = pasted.replaceAll("[\\s\\h]+", " ").strip();
		return collapsed.isEmpty() ? null : collapsed;
	}

	/** The identity form of a description: lower case, whitespace collapsed to one space. */
	static String identity(String description) {
		return description.toLowerCase(Locale.ROOT).replaceAll("[\\s\\h]+", " ").strip();
	}

}
