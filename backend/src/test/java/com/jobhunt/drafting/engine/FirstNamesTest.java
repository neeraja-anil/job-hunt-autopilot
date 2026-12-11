package com.jobhunt.drafting.engine;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** The {@code {first_name}} rules (story 11, "Named contact" row). */
class FirstNamesTest {

	@Test
	void theFirstWordWithTrailingPunctuationOff() {
		assertThat(FirstNames.of("Anu Mathew")).isEqualTo("Anu");
		assertThat(FirstNames.of("Anu, Mathew")).isEqualTo("Anu");
		assertThat(FirstNames.of("Anu.")).isEqualTo("Anu");
		assertThat(FirstNames.of("  Anu;  ")).isEqualTo("Anu");
	}

	@Test
	void honorificsAreSkipped() {
		assertThat(FirstNames.of("Dr. Anu Mathew")).isEqualTo("Anu");
		assertThat(FirstNames.of("Mrs Priya Nair")).isEqualTo("Priya");
		assertThat(FirstNames.of("Shri. Smt. Lakshmi")).isEqualTo("Lakshmi");
		assertThat(FirstNames.of("Prof")).isEqualTo("Hiring Team");
	}

	@Test
	void aRoleOrANameWithNoLettersIsTheHiringTeam() {
		for (String name : new String[] { "HR Team", "Talent Acquisition", "Recruiter", "Recruitment Cell",
				"Hiring Manager", "Team Lead", "Careers", "Admin Office", "...", ", ; .", "123", "", "   " }) {
			assertThat(FirstNames.of(name)).as(name).isEqualTo("Hiring Team");
		}
		assertThat(FirstNames.of(null)).isEqualTo("Hiring Team");
	}

	@Test
	void claudesFirstNameMustBeAPersonalWordOfTheName() {
		assertThat(FirstNames.matching("mathew", "Dr. Anu Mathew")).contains("Mathew");
		assertThat(FirstNames.matching("Dr", "Dr. Anu Mathew")).isEmpty();
		assertThat(FirstNames.matching("Hiring Team", "HR Team")).contains("Hiring Team");
		assertThat(FirstNames.matching("HR", "HR Team")).isEmpty();
		assertThat(FirstNames.matching("Hiring Team", null)).contains("Hiring Team");
	}

}
