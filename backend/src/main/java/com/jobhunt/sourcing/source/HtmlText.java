package com.jobhunt.sourcing.source;

import java.util.Set;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.select.NodeVisitor;

/**
 * Turns a source's HTML description into plain text: block elements become paragraphs separated by a blank line,
 * list items become {@code "- "} lines, {@code <br>} a line break, and runs of whitespace one space. Parses with
 * {@link Jsoup#parse(String)} only; nothing is fetched.
 */
public final class HtmlText {

	private static final Set<String> BLOCKS = Set.of("address", "article", "aside", "blockquote", "dd", "div", "dl",
			"dt", "figcaption", "figure", "footer", "h1", "h2", "h3", "h4", "h5", "h6", "header", "hr", "main", "nav",
			"ol", "p", "pre", "section", "table", "tr", "ul");

	private HtmlText() {
	}

	/** The plain text, or {@code null} when the HTML is {@code null} or has no text. */
	public static String toText(String html) {
		if (html == null || html.isBlank()) {
			return null;
		}
		Collector collector = new Collector();
		Jsoup.parse(html).body().traverse(collector);
		String text = collector.text();
		return text.isEmpty() ? null : text;
	}

	private static final class Collector implements NodeVisitor {

		private final StringBuilder out = new StringBuilder();

		/** 0: inline; 1: a line break is due; 2: a paragraph break is due. */
		private int pendingBreak;

		/** A list item's {@code "- "} was just written: a block opening inside the item must not break the line. */
		private boolean afterBullet;

		/** Where the current bullet, and the break before it, started; an item with no text is removed. */
		private int bulletStart;

		private int breakBeforeBullet;

		@Override
		public void head(Node node, int depth) {
			if (node instanceof TextNode text) {
				appendText(text.text());
			}
			else if (node instanceof Element element) {
				String tag = element.normalName();
				if (tag.equals("li")) {
					requestBreak(1);
					bulletStart = out.length();
					breakBeforeBullet = pendingBreak;
					appendRaw("- ");
					afterBullet = true;
				}
				else if (tag.equals("br")) {
					requestBreak(1);
				}
				else if (BLOCKS.contains(tag)) {
					requestBreak(blockBreak(element));
				}
				else if (tag.equals("td") || tag.equals("th")) {
					appendText(" ");
				}
			}
		}

		@Override
		public void tail(Node node, int depth) {
			if (node instanceof Element element) {
				String tag = element.normalName();
				if (tag.equals("li")) {
					if (afterBullet) {
						out.setLength(bulletStart);
						pendingBreak = breakBeforeBullet;
						afterBullet = false;
					}
					requestBreak(1);
				}
				else if (BLOCKS.contains(tag)) {
					requestBreak(blockBreak(element));
				}
			}
		}

		/** A paragraph break, except inside a list item, where blocks only break the line. */
		private static int blockBreak(Element element) {
			for (Element parent = element.parent(); parent != null; parent = parent.parent()) {
				if (parent.normalName().equals("li")) {
					return 1;
				}
			}
			return 2;
		}

		private void requestBreak(int kind) {
			if (afterBullet) {
				return;
			}
			pendingBreak = Math.max(pendingBreak, kind);
		}

		private void appendText(String text) {
			String collapsed = text.replace(' ', ' ').replaceAll("\\s+", " ");
			if (collapsed.isBlank()) {
				if (!collapsed.isEmpty() && pendingBreak == 0 && !out.isEmpty() && !endsWithSpace()) {
					out.append(' ');
				}
				return;
			}
			if (pendingBreak > 0 || out.isEmpty() || endsWithSpace()) {
				collapsed = collapsed.stripLeading();
			}
			appendRaw(collapsed);
		}

		private void appendRaw(String text) {
			if (pendingBreak > 0 && !out.isEmpty()) {
				stripTrailingSpaces();
				out.append(pendingBreak == 2 ? "\n\n" : "\n");
			}
			pendingBreak = 0;
			afterBullet = false;
			out.append(text);
		}

		private boolean endsWithSpace() {
			return !out.isEmpty() && out.charAt(out.length() - 1) == ' ';
		}

		private void stripTrailingSpaces() {
			while (endsWithSpace()) {
				out.setLength(out.length() - 1);
			}
		}

		String text() {
			stripTrailingSpaces();
			return out.toString().strip();
		}

	}

}
