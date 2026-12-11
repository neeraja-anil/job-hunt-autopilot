package com.jobhunt.sourcing.posting;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class NormalizationTest {

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { //
			"Alkira, Inc.|alkira", //
			"DataKrew Pvt. Ltd.|datakrew", //
			"Nestifytech Solutions Private Limited|nestifytech solutions", //
			"ACME Payments Private Limited|acme payments", //
			"Acme Payments Pvt Ltd|acme payments", //
			"Rackspace US, Inc.|rackspace us", //
			"JPMorgan Chase & Co.|jpmorgan chase", //
			"Initech LLC|initech", //
			"Photon Interactive UK Limited|photon interactive uk", //
			"  The   COOL Company |the cool company", //
			"Limited|limited", //
			"Outreach.io|outreach io", //
			"Nestlé S.A.|nestle s a", //
			"Société Générale|societe generale" })
	void companiesLoseCasePunctuationAndLegalSuffixes(String company, String normalized) {
		assertThat(Normalization.company(company)).isEqualTo(normalized);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { //
			"Sr. Software Engineer - Backend|sr software engineer backend", //
			"JAVA BACKEND DEVELOPER|java backend developer", //
			"Java  Backend\tDeveloper|java backend developer", //
			"Intern – Java|intern java", //
			"Women's Tech Lead|womens tech lead", //
			"Front-End Engineer (React/Next.js)|front end engineer react next js", //
			"🌎 Software Engineer|software engineer", //
			"C++ Developer|c++ developer", //
			"Backend Developer (.NET - C#)|backend developer net c#" })
	void titlesLoseCasePunctuationAndExtraWhitespace(String title, String normalized) {
		assertThat(Normalization.title(title)).isEqualTo(normalized);
	}

	@Test
	void accentsAreDropped() {
		assertThat(Normalization.company("Nestlé")).isEqualTo(Normalization.company("Nestle")).isEqualTo("nestle");
		assertThat(Normalization.title("Développeur Java")).isEqualTo("developpeur java");
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "Remote|remote", "Kochi, Kerala|kochi kerala", " BANGALORE |bangalore" })
	void locationsWithoutRestrictionsAreNormalizedLikeText(String location, String normalized) {
		assertThat(Normalization.location(location, List.of())).isEqualTo(normalized);
	}

	@Test
	void locationRestrictionsArePartOfTheLocationKey() {
		assertThat(Normalization.location("Remote", List.of("Sri Lanka", "India")))
			.isEqualTo(Normalization.location("Remote", List.of("INDIA", "sri lanka", "India")))
			.isEqualTo("remote | india | sri lanka");
		assertThat(Normalization.location("Remote", List.of("USA")))
			.isNotEqualTo(Normalization.location("Remote", List.of("India")))
			.isNotEqualTo(Normalization.location("Remote", List.of()));
		assertThat(Normalization.location("Remote", List.of(" ", "--"))).isEqualTo("remote");
	}

}
