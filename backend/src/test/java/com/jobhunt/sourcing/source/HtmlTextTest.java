package com.jobhunt.sourcing.source;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class HtmlTextTest {

	@Test
	void blocksBecomeParagraphsAndListItemsBecomeLines() {
		String html = "<h3>About <a href=\"https://x.test\">Acme</a>\n</h3><p>We build   things.</p>"
				+ "<ul>\n<li><p>Java 21</p></li>\n<li>Spring&nbsp;Boot</li>\n</ul><p>Line one<br>line two</p>";

		assertThat(HtmlText.toText(html)).isEqualTo("""
				About Acme

				We build things.

				- Java 21
				- Spring Boot

				Line one
				line two""");
	}

	@Test
	void anEmptyListItemLeavesNoBullet() {
		assertThat(HtmlText.toText("<p>Perks</p><ul><li></li><li>Item</li><li> </li><li><p></p></li><li>Last</li></ul>"))
			.isEqualTo("Perks\n\n- Item\n- Last");
		assertThat(HtmlText.toText("<ul><li></li><li>Only</li></ul>")).isEqualTo("- Only");
	}

	@Test
	void inlineMarkupKeepsWordsApartOnlyWhereTheHtmlDoes() {
		assertThat(HtmlText.toText("<p>Hiring a <strong>Java</strong> dev at <em>Acme</em>’s office.</p>"))
			.isEqualTo("Hiring a Java dev at Acme’s office.");
	}

	@Test
	void entitiesAreDecodedAndTagsNeverSurvive() {
		assertThat(HtmlText.toText("<p>Skills &amp; knowledge &lt;b&gt;</p><script>alert(1)</script>"))
			.isEqualTo("Skills & knowledge <b>");
	}

	@Test
	void blankOrMissingHtmlHasNoText() {
		assertThat(HtmlText.toText(null)).isNull();
		assertThat(HtmlText.toText("  ")).isNull();
		assertThat(HtmlText.toText("<p> </p><div></div>")).isNull();
	}

}
