package com.jobhunt.ats.scan;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The resume-pipeline lens's five format checks ({@code lens.py} {@code format_checks}), ported. */
class AtsFormatChecksTest {

	static final AtsFormatChecks CHECKS = new AtsFormatChecks(List.of("Java Developer", "Backend Engineer Java"),
			List.of("Kochi", "Bangalore", "Kerala"));

	/** A resume that passes all five. */
	static final String GOOD = """
			ASHA MENON
			Java Developer
			Kochi, Kerala | asha.menon@example.com | +91 98765 43210
			SUMMARY
			Three years of Java.
			SKILLS
			Java, Spring Boot
			PROFESSIONAL EXPERIENCE
			Acme, 2022 to now
			EDUCATION
			B.Tech
			""";

	@Test
	void aWellFormedResumePassesAllFiveInTheLensOrder() {
		List<AtsFormatCheckView> checks = CHECKS.check(GOOD);

		assertThat(checks).extracting(AtsFormatCheckView::check)
			.containsExactly(AtsFormatCheck.HEADINGS, AtsFormatCheck.TITLE_IN_HEADER, AtsFormatCheck.EMAIL,
					AtsFormatCheck.PHONE, AtsFormatCheck.CITY_IN_HEADER);
		assertThat(checks).extracting(AtsFormatCheckView::label)
			.containsExactly("Standard section headings extract (any common wording)",
					"A target title appears in the header", "Email present", "Phone present",
					"A target city appears in the header");
		assertThat(checks).allMatch(AtsFormatCheckView::pass);
		assertThat(checks).allMatch(check -> check.missing().isEmpty());
	}

	// Story 19b: any common heading, in any case, alone on its line.

	/** The user's own resume's headings. */
	static final String USERS = """
			ASHA MENON
			Java Developer
			Kochi, Kerala | asha.menon@example.com | +91 98765 43210
			Professional Summary
			Three years of Java.
			Experience
			Acme, 2022 to now
			Technical Skills
			Java, Spring Boot
			Education
			B.Tech
			""";

	@Test
	void skillBuiltHeadingsPass() {
		assertThat(headings(GOOD).pass()).isTrue();
		assertThat(headings(GOOD).missing()).isEmpty();
	}

	@Test
	void theUsersResumeHeadingsPass() {
		AtsFormatCheckView headings = headings(USERS);

		assertThat(headings.pass()).isTrue();
		assertThat(headings.missing()).isEmpty();
		assertThat(CHECKS.check(USERS)).allMatch(AtsFormatCheckView::pass);
	}

	@Test
	void aHeadingWithATrailingColonCounts() {
		String colon = USERS.replace("Technical Skills", "Skills:");

		assertThat(AtsFormatChecks.missingSections(colon)).isEmpty();
		assertThat(AtsFormatChecks.missingSections(USERS.replace("Technical Skills", "  SKILLS :  "))).isEmpty();
		assertThat(AtsFormatChecks.missingSections(USERS.replace("Technical Skills", "Skills::")))
			.as("only one colon is dropped")
			.containsExactly("Skills");
	}

	@Test
	void aHeadingWordInsideASentenceDoesNotCount() {
		String sentence = USERS.replace("Experience\n", "")
			.replace("Three years of Java.", "5 years of experience in Java");

		AtsFormatCheckView headings = headings(sentence);

		assertThat(headings.pass()).isFalse();
		assertThat(headings.missing()).containsExactly("Experience");
		assertThat(AtsFormatChecks.missingSections("Skills: Java, Spring\nSummary of work\nEducation"))
			.as("a heading must be the whole line")
			.containsExactly("Summary", "Skills", "Experience");
	}

	@Test
	void aMissingSectionFailsAndIsNamed() {
		AtsFormatCheckView headings = headings(USERS.replace("Education\n", ""));

		assertThat(headings.pass()).isFalse();
		assertThat(headings.missing()).containsExactly("Education");
		assertThat(headings(GOOD.replace("EDUCATION", "")).missing()).containsExactly("Education");
		assertThat(headings("").missing()).containsExactly("Summary", "Skills", "Experience", "Education");
	}

	@Test
	void everyListedHeadingCountsInAnyCase() {
		for (AtsFormatChecks.Section section : AtsFormatChecks.SECTIONS) {
			for (String heading : section.headings()) {
				assertThat(AtsFormatChecks.missingSections(heading.toUpperCase(Locale.ROOT)))
					.as(heading)
					.doesNotContain(section.name());
			}
		}
		assertThat(AtsFormatChecks.SECTIONS).extracting(AtsFormatChecks.Section::name)
			.containsExactly("Summary", "Skills", "Experience", "Education");
	}

	@Test
	void spacesInsideAndAroundAHeadingAreOneSpace() {
		assertThat(AtsFormatChecks.missingSections(USERS.replace("Technical Skills", "Technical  Skills"))).isEmpty();
		assertThat(AtsFormatChecks.missingSections(USERS.replace("Technical Skills", "\u00A0Skills\u00A0"))).isEmpty();
		assertThat(AtsFormatChecks.missingSections(USERS.replace("Technical Skills", "Technical\u202FSkills\u2007:")))
			.isEmpty();
	}

	/** The spec's "Accepted headings, per section", copied as written: every one finds its section and no other. */
	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			Summary                   | Summary
			Professional Summary      | Summary
			Profile                   | Summary
			Professional Profile      | Summary
			Career Summary            | Summary
			Career Profile            | Summary
			About Me                  | Summary
			Objective                 | Summary
			Career Objective          | Summary
			Skills                    | Skills
			Technical Skills          | Skills
			Core Skills               | Skills
			Key Skills                | Skills
			Skills & Tools            | Skills
			Technologies              | Skills
			Tech Stack                | Skills
			Core Competencies         | Skills
			Experience                | Experience
			Professional Experience   | Experience
			Work Experience           | Experience
			Employment                | Experience
			Employment History        | Experience
			Work History              | Experience
			Career History            | Experience
			Education                 | Education
			Academic Background       | Education
			Educational Qualifications | Education
			Qualifications            | Education
			""")
	void everyAcceptedHeadingFindsItsSection(String heading, String section) {
		List<String> others = AtsFormatChecks.SECTIONS.stream()
			.map(AtsFormatChecks.Section::name)
			.filter(name -> !name.equals(section))
			.toList();

		assertThat(AtsFormatChecks.missingSections(heading)).containsExactlyElementsOf(others);
	}

	@Test
	void theSectionsHoldExactlyTheSpecsHeadings() {
		assertThat(AtsFormatChecks.SECTIONS).extracting(AtsFormatChecks.Section::name)
			.containsExactly("Summary", "Skills", "Experience", "Education");
		assertThat(AtsFormatChecks.SECTIONS.get(0).headings()).isEqualTo(Set.of("summary", "professional summary",
				"profile", "professional profile", "career summary", "career profile", "about me", "objective",
				"career objective"));
		assertThat(AtsFormatChecks.SECTIONS.get(1).headings()).isEqualTo(Set.of("skills", "technical skills",
				"core skills", "key skills", "skills & tools", "technologies", "tech stack", "core competencies"));
		assertThat(AtsFormatChecks.SECTIONS.get(2).headings()).isEqualTo(Set.of("experience",
				"professional experience", "work experience", "employment", "employment history", "work history",
				"career history"));
		assertThat(AtsFormatChecks.SECTIONS.get(3).headings()).isEqualTo(Set.of("education", "academic background",
				"educational qualifications", "qualifications"));
	}

	@Test
	void onlyTheHeadingsCheckNamesMissingSections() {
		assertThat(CHECKS.check("nothing here")).filteredOn(check -> check.check() != AtsFormatCheck.HEADINGS)
			.allMatch(check -> check.missing().isEmpty());
	}

	@Test
	void titleAndCityCountOnlyInTheFirstSixLines() {
		String late = """
				ASHA MENON
				asha.menon@example.com
				+91 98765 43210
				SUMMARY
				SKILLS
				PROFESSIONAL EXPERIENCE
				EDUCATION
				line 8
				line 9
				Java Developer in Kochi
				""";

		Map<AtsFormatCheck, Boolean> checks = pass(late);

		assertThat(checks).containsEntry(AtsFormatCheck.TITLE_IN_HEADER, false)
			.containsEntry(AtsFormatCheck.CITY_IN_HEADER, false)
			.containsEntry(AtsFormatCheck.HEADINGS, true)
			.containsEntry(AtsFormatCheck.EMAIL, true)
			.containsEntry(AtsFormatCheck.PHONE, true);
		assertThat(pass("1\n2\n3\n4\n5\nJava Developer in Kochi\nmore")).as("on line 6 they count")
			.containsEntry(AtsFormatCheck.TITLE_IN_HEADER, true)
			.containsEntry(AtsFormatCheck.CITY_IN_HEADER, true);
	}

	@Test
	void titleAndCityMatchAsWholeTermsIgnoringCase() {
		assertThat(pass("JAVA DEVELOPER\nkochi")).containsEntry(AtsFormatCheck.TITLE_IN_HEADER, true)
			.containsEntry(AtsFormatCheck.CITY_IN_HEADER, true);
		assertThat(pass("Java Developers\nKochiwala")).containsEntry(AtsFormatCheck.TITLE_IN_HEADER, false)
			.containsEntry(AtsFormatCheck.CITY_IN_HEADER, false);
	}

	@Test
	void aCompositeCityEntryMatchesAnyOfItsPlaces() {
		AtsFormatChecks composite = new AtsFormatChecks(List.of("Java Developer"),
				List.of("Kochi / Ernakulam, Kerala", "Remote (India)", "Hybrid (Pune)"));

		assertThat(composite.check("ASHA MENON\nKochi").get(4).pass()).isTrue();
		assertThat(composite.check("ASHA MENON\nErnakulam").get(4).pass()).isTrue();
		assertThat(composite.check("ASHA MENON\nPune").get(4).pass()).as("work style dropped, place kept").isTrue();
		assertThat(composite.check("ASHA MENON\nIndia, remote").get(4).pass()).as("a remote entry names no place")
			.isFalse();
		assertThat(composite.check("ASHA MENON\nHybrid").get(4).pass()).isFalse();
		assertThat(AtsFormatChecks.cityParts("Kochi / Ernakulam, Kerala, India")).containsExactly("Kochi", "Ernakulam",
				"Kerala", "India");
		assertThat(AtsFormatChecks.cityParts("KL, Kochi")).as("two characters or fewer dropped")
			.containsExactly("Kochi");
	}

	@Test
	void aBlankTitleOrCityMatchesNothing() {
		AtsFormatChecks blank = new AtsFormatChecks(List.of("", "  "), List.of("", " / "));

		assertThat(blank.check(GOOD)).filteredOn(check -> check.check() == AtsFormatCheck.TITLE_IN_HEADER
				|| check.check() == AtsFormatCheck.CITY_IN_HEADER)
			.extracting(AtsFormatCheckView::pass)
			.containsExactly(false, false);
	}

	@Test
	void theHeaderSplitsLinesAsPythonDoes() {
		assertThat(AtsFormatChecks.header("1\r\n2\r3\f4\u20285\n6\n7")).isEqualTo("1\n2\n3\n4\n5\n6");
		assertThat(AtsFormatChecks.header("only")).isEqualTo("only");
		assertThat(pass("a\fb\fc\fd\fe\ff\fJava Developer Kochi")).as("a form feed ends a line")
			.containsEntry(AtsFormatCheck.TITLE_IN_HEADER, false);
	}

	@Test
	void emailAndPhoneUseTheLensPatternsAnywhere() {
		assertThat(pass(GOOD.replace("asha.menon@example.com", "asha.menon at example dot com")))
			.containsEntry(AtsFormatCheck.EMAIL, false);
		assertThat(pass(GOOD.replace("+91 98765 43210", ""))).containsEntry(AtsFormatCheck.PHONE, false);
		assertThat(pass(GOOD.replace("+91 98765 43210", "") + "\nCall 9876543210")).containsEntry(AtsFormatCheck.PHONE,
				true);
		assertThat(pass(GOOD.replace("+91 98765 43210", "") + "\n2019-2023"))
			.as("a short number is not a phone")
			.containsEntry(AtsFormatCheck.PHONE, false);
		assertThat(pass("x\n".repeat(20) + "first.last+jobs@mail.example.co.in")).containsEntry(AtsFormatCheck.EMAIL,
				true);
	}

	private static AtsFormatCheckView headings(String resume) {
		return CHECKS.check(resume).get(0);
	}

	private static Map<AtsFormatCheck, Boolean> pass(String resume) {
		return CHECKS.check(resume)
			.stream()
			.collect(Collectors.toMap(AtsFormatCheckView::check, AtsFormatCheckView::pass));
	}

}
