package com.jobhunt.drafting.template;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * Fitting the referral connection note in 199 characters (story 14, "Short note", "Long note" and "Can't fit" rows):
 * every shortening step in order, the 199 boundary, and never a word cut.
 */
class ReferralNotesTest {

	private static final String NOTE = ReferralTemplates.load(DraftTemplateTest.TEMPLATES).note();

	/** The template's own text, without its three placeholders. */
	private static final int FIXED = 151;

	@Test
	void theTemplateLeaves48CharactersForTheThreePlaceholders() {
		assertThat(ReferralNotes.length(NOTE, 0, "", "")).isEqualTo(FIXED);
		assertThat(NOTE.length()).as("the base text, message-templates.md §2").isEqualTo(184);
	}

	@Test
	void aShortNoteKeepsTheFullNames() {
		ReferralNotes.Fitted fitted = ReferralNotes.fit(NOTE, "Rahul", "Java Developer", "Acme").orElseThrow();

		assertThat(fitted).isEqualTo(new ReferralNotes.Fitted("Java Developer", "Acme", false));
		assertThat(filled("Rahul", fitted)).isEqualTo("Hi Rahul, I'm a Java/Spring Boot engineer (3+ yrs, fintech"
				+ " payments) applying for Java Developer at Acme. Would you be open to referring me? Happy to share my"
				+ " resume. Thanks!");
	}

	@Test
	void aLongNoteDropsTheCompanysLegalFormAndTheRolesNoise() {
		ReferralNotes.Fitted fitted = ReferralNotes
			.fit(NOTE, "Rahul", "Senior Backend Engineer - Java | Immediate Joiner", "ThoughtMinds System Pvt Ltd")
			.orElseThrow();

		assertThat(fitted).isEqualTo(new ReferralNotes.Fitted("Senior Backend Engineer", "ThoughtMinds System", false));
		assertThat(filled("Rahul", fitted)).hasSize(198)
			.contains("applying for Senior Backend Engineer at ThoughtMinds System.");
	}

	@Test
	void step1TheCompanysLegalFormGoesFirstAndAloneWhenThatIsEnough() {
		ReferralNotes.Fitted fitted = ReferralNotes
			.fit(NOTE, "Rahul", "Senior Java Developer", "Acme Technologies Pvt. Ltd.")
			.orElseThrow();

		assertThat(fitted).isEqualTo(new ReferralNotes.Fitted("Senior Java Developer", "Acme Technologies", false));
	}

	@Test
	void step2ThenAnythingAfterASeparatorInTheCompany() {
		assertThat(ReferralNotes.fit(NOTE, "Rahul", "Senior Java Developer", "Acme Labs | A Zeta Company"))
			.contains(new ReferralNotes.Fitted("Senior Java Developer", "Acme Labs", false));
		assertThat(ReferralNotes.fit(NOTE, "Rahul", "Senior Java Developer", "Acme Labs (India Development)"))
			.contains(new ReferralNotes.Fitted("Senior Java Developer", "Acme Labs", false));
		assertThat(ReferralNotes.fit(NOTE, "Rahul", "Senior Java Developer", "Acme Labs - India Development"))
			.contains(new ReferralNotes.Fitted("Senior Java Developer", "Acme Labs", false));
	}

	@Test
	void step2DropsALegalFormThatEndsTheCompanyOnceItsNoiseIsGone() {
		String role = "Senior Java Developer Payments Team";

		assertThat(ReferralNotes.fit(NOTE, "Rahul", role, "Acme Pvt Ltd (India Development Centre)"))
			.as("the role is not shortened")
			.contains(new ReferralNotes.Fitted(role, "Acme", false));
	}

	@Test
	void step3KeepsPunctuationThatIsPartOfAWord() {
		assertThat(ReferralNotes.fit(NOTE, "Rahul", "Java Developer C++ | Immediate joiner wanted", "Acme"))
			.contains(new ReferralNotes.Fitted("Java Developer C++", "Acme", false));
		assertThat(ReferralNotes.fit(NOTE, "Rahul", "Backend Engineer Sr. (Payments Platform, Kafka, Remote)", "Acme"))
			.contains(new ReferralNotes.Fitted("Backend Engineer Sr.", "Acme", false));
	}

	@Test
	void step4KeepsPunctuationThatIsPartOfAWord() {
		assertThat(ReferralNotes.fit(NOTE, "Rahul", "Lead Embedded Software Engineer C++ Linux Drivers", "Acme"))
			.contains(new ReferralNotes.Fitted("Lead Embedded Software Engineer C++", "Acme", false));
		assertThat(ReferralNotes.fit(NOTE, "Rahul", "Lead Embedded Software Engineer Sr. Linux Drivers", "Acme"))
			.contains(new ReferralNotes.Fitted("Lead Embedded Software Engineer Sr.", "Acme", false));
		assertThat(ReferralNotes.withoutLastWord("Java Developer - Remote")).contains("Java Developer");
	}

	@Test
	void step3ThenAnythingAfterASeparatorInTheRole() {
		assertThat(ReferralNotes.fit(NOTE, "Rahul", "Java Developer (Spring Boot, Kafka, Microservices)", "Acme"))
			.contains(new ReferralNotes.Fitted("Java Developer", "Acme", false));
	}

	@Test
	void aHyphenInsideAWordIsNotASeparator() {
		assertThat(ReferralNotes.beforeSeparator("Full-Stack Developer")).isEqualTo("Full-Stack Developer");
		assertThat(ReferralNotes.beforeSeparator("(Remote) Developer")).as("nothing would be left")
			.isEqualTo("(Remote) Developer");
	}

	@Test
	void step4ThenTheRolesTrailingWholeWordsOneAtATime() {
		String role = "Senior Software Engineer Backend Platform Payments Team";

		ReferralNotes.Fitted fitted = ReferralNotes.fit(NOTE, "Rahul", role, "Acme").orElseThrow();

		assertThat(fitted).isEqualTo(new ReferralNotes.Fitted("Senior Software Engineer Backend", "Acme", false));
		assertThat(wholeWordPrefix(fitted.roleTitle(), role)).isTrue();
	}

	@Test
	void aDroppedWordNeverLeavesAConnectorOrPunctuationAtTheEnd() {
		assertThat(ReferralNotes.withoutLastWord("Java and Spring")).contains("Java");
		assertThat(ReferralNotes.withoutLastWord("Java, Spring")).contains("Java");
		assertThat(ReferralNotes.withoutLastWord("Developer")).isEmpty();
	}

	@Test
	void step5LastTheFirstNameBecomesThere() {
		String role = "SuperCalifragilisticExpialidociousXY";

		ReferralNotes.Fitted fitted = ReferralNotes.fit(NOTE, "Venkatasubramanian", role, "Acme").orElseThrow();

		assertThat(fitted).isEqualTo(new ReferralNotes.Fitted(role, "Acme", true));
		String stored = Placeholders.fill(NOTE, Map.of(Placeholders.ROLE_TITLE, fitted.roleTitle(),
				Placeholders.COMPANY, fitted.company()));
		assertThat(ReferralNotes.greet(stored, "Venkatasubramanian Iyer")).startsWith("Hi there, ").hasSizeLessThan(200);
		assertThat(ReferralNotes.greet(stored, "Anu Mathew")).as("a shorter name after a rename fits")
			.startsWith("Hi Anu, ");
	}

	@Test
	void aRoleOf150CharactersWithNoSpaceCannotFit() {
		assertThat(ReferralNotes.fit(NOTE, "Rahul", "X".repeat(150), "Acme")).isEmpty();
		assertThat(ReferralNotes.TOO_LONG).isEqualTo("The note can't fit in 199 characters; edit it by hand");
	}

	@Test
	void aRoleOf150CharactersOfWordsLosesTrailingWordsUntilItFits() {
		String role = String.join(" ", Collections.nCopies(16, "Engineer")) + " Leader";
		assertThat(role).hasSize(150);

		ReferralNotes.Fitted fitted = ReferralNotes.fit(NOTE, "Rahul", role, "Acme").orElseThrow();

		assertThat(filled("Rahul", fitted)).hasSizeLessThanOrEqualTo(199);
		assertThat(wholeWordPrefix(fitted.roleTitle(), role)).isTrue();
		assertThat(fitted.roleTitle()).isEqualTo("Engineer Engineer Engineer Engineer");
	}

	@Test
	void exactly199CharactersFitsAnd200DoesNot() {
		String role39 = "a".repeat(33) + " Javas";
		String role40 = "a".repeat(34) + " Javas";

		ReferralNotes.Fitted exact = ReferralNotes.fit(NOTE, "Rahul", role39, "Acme").orElseThrow();
		ReferralNotes.Fitted over = ReferralNotes.fit(NOTE, "Rahul", role40, "Acme").orElseThrow();

		assertThat(exact.roleTitle()).isEqualTo(role39);
		assertThat(filled("Rahul", exact)).hasSize(199);
		assertThat(over.roleTitle()).isEqualTo("a".repeat(34));
		assertThat(filled("Rahul", over)).hasSize(194);
	}

	@Test
	void aShortNameFitsWithRoomForThereSoAReadCanAlwaysFallBack() {
		String role39 = "a".repeat(33) + " Javas";

		ReferralNotes.Fitted fitted = ReferralNotes.fit(NOTE, "Anu", role39, "Acme").orElseThrow();
		String stored = Placeholders.fill(NOTE, Map.of(Placeholders.ROLE_TITLE, fitted.roleTitle(),
				Placeholders.COMPANY, fitted.company()));

		assertThat(ReferralNotes.greet(stored, "Anu")).hasSize(197);
		assertThat(ReferralNotes.greet(stored, "Kavitha")).as("too long by name: there").startsWith("Hi there, ")
			.hasSize(199);
	}

	@Test
	void theGreetingIsTheFirstNameOfTheCurrentName() {
		String stored = "Hi {first_name}, hello.";

		assertThat(ReferralNotes.greet(stored, "Rahul M.")).isEqualTo("Hi Rahul, hello.");
		assertThat(ReferralNotes.greet(stored, "Dr. Anu Mathew")).isEqualTo("Hi Anu, hello.");
		assertThat(ReferralNotes.greet(stored, "HR Team")).as("no person named").isEqualTo("Hi there, hello.");
	}

	private static String filled(String firstName, ReferralNotes.Fitted fitted) {
		return Placeholders.fill(NOTE, Map.of(Placeholders.FIRST_NAME, firstName, Placeholders.ROLE_TITLE,
				fitted.roleTitle(), Placeholders.COMPANY, fitted.company()));
	}

	/** Whether {@code shorter}'s words are the first words of {@code full}, each whole. */
	private static boolean wholeWordPrefix(String shorter, String full) {
		List<String> words = Arrays.asList(full.split(" "));
		List<String> kept = Arrays.asList(shorter.split(" "));
		return kept.size() <= words.size() && words.subList(0, kept.size()).equals(kept);
	}

}
