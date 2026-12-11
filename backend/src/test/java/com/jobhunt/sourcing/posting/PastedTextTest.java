package com.jobhunt.sourcing.posting;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PastedTextTest {

	@Test
	void plainTextKeepsItsLinesWithSpacesCollapsedAndAtMostOneBlankLine() {
		String pasted = "  About the role \r\n\r\n\r\n We  need\ta   Java developer.  Now.\n- Spring Boot\n- Kafka  \n\n\n";
		assertThat(PastedText.description(pasted))
			.isEqualTo("About the role\n\nWe need a Java developer. Now.\n- Spring Boot\n- Kafka");
	}

	@Test
	void htmlIsStrippedToPlainText() {
		String pasted = "<p>About the <b>role</b></p><ul><li>Spring Boot</li><li>Kafka</li></ul><p>Apply by email</p>";
		assertThat(PastedText.looksLikeHtml(pasted)).isTrue();
		assertThat(PastedText.description(pasted))
			.isEqualTo("About the role\n\n- Spring Boot\n- Kafka\n\nApply by email");
	}

	@Test
	void textThatOnlyLooksLikeAngleBracketsIsNotHtml() {
		String pasted = "Java generics: List<String> and Map<K, V>; C++ < Java > COBOL.";
		assertThat(PastedText.looksLikeHtml(pasted)).isFalse();
		assertThat(PastedText.description(pasted)).isEqualTo(pasted);
	}

	@Test
	void blankOrTagOnlyDescriptionsAreNone() {
		assertThat(PastedText.description(null)).isNull();
		assertThat(PastedText.description(" \n\t ")).isNull();
		assertThat(PastedText.description("<p> </p><br>")).isNull();
	}

	@Test
	void theIdentityIgnoresCaseAndHowTheTextIsSpacedOrBroken() {
		String once = PastedText.identity(PastedText.description("Java Developer\n\nSpring Boot, Kafka.\nApply now."));
		String again = PastedText
			.identity(PastedText.description("  java developer   spring boot,\tkafka.\r\n\r\n\r\nAPPLY NOW. "));
		String asHtml = PastedText.identity(
				PastedText.description("<p>Java Developer</p><p>Spring Boot, Kafka.<br>Apply now.</p>"));
		assertThat(once).isEqualTo("java developer spring boot, kafka. apply now.").isEqualTo(again).isEqualTo(asHtml);
		assertThat(PostingIntakeService.sha256(once)).isEqualTo(PostingIntakeService.sha256(again));
		assertThat(PastedText.identity(PastedText.description("Java Developer. Spring Boot, Kafka. Apply later.")))
			.isNotEqualTo(once);
	}

	@Test
	void aFieldIsOneLineStripped() {
		assertThat(PastedText.field("  Java \n Backend\tDeveloper ")).isEqualTo("Java Backend Developer");
		assertThat(PastedText.field("   ")).isNull();
		assertThat(PastedText.field(null)).isNull();
	}

}
