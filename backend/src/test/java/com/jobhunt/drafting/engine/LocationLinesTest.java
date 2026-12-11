package com.jobhunt.drafting.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.jobhunt.sourcing.WorkMode;
import org.junit.jupiter.api.Test;

/** The {@code {location_line}} rules (story 11, "Location lines" row). */
class LocationLinesTest {

	private static final List<String> CITIES = List.of("Kochi", "Bangalore", "Kerala");

	@Test
	void theFiveLines() {
		assertThat(LocationLines.line(WorkMode.REMOTE, "Anywhere", CITIES)).isEqualTo("open to remote work");
		assertThat(LocationLines.line(WorkMode.HYBRID, "Bangalore, Karnataka", CITIES))
			.isEqualTo("happy to work hybrid from Bangalore");
		assertThat(LocationLines.line(WorkMode.ONSITE, "Kochi, Kerala", CITIES))
			.isEqualTo("happy to work from the Kochi office");
		assertThat(LocationLines.line(WorkMode.ONSITE, "Pune, Maharashtra, India", CITIES))
			.isEqualTo("open to relocating to Pune");
		assertThat(LocationLines.line(WorkMode.UNKNOWN, "Kochi", CITIES))
			.isEqualTo("open to remote, hybrid or on-site work");
	}

	@Test
	void aliasesNameTheProfilesCity() {
		assertThat(LocationLines.line(WorkMode.HYBRID, "Bengaluru", CITIES)).isEqualTo("happy to work hybrid from Bangalore");
		assertThat(LocationLines.line(WorkMode.ONSITE, "Infopark, Kakkanad", CITIES))
			.isEqualTo("happy to work from the Kochi office");
		assertThat(LocationLines.line(WorkMode.ONSITE, "Bengaluru, India", CITIES))
			.isEqualTo("open to relocating to Bangalore");
	}

	@Test
	void hybridOutsideTheProfilesCitiesOrNoCityToName() {
		assertThat(LocationLines.line(WorkMode.HYBRID, "Thrissur, Kerala", CITIES))
			.isEqualTo("open to relocating to Thrissur");
		assertThat(LocationLines.line(WorkMode.HYBRID, "India", CITIES)).isEqualTo("open to remote, hybrid or on-site work");
		assertThat(LocationLines.line(WorkMode.ONSITE, "", CITIES)).isEqualTo("open to remote, hybrid or on-site work");
		assertThat(LocationLines.line(WorkMode.HYBRID, "Kerala", CITIES)).as("a state is not a city")
			.isEqualTo("open to remote, hybrid or on-site work");
	}

	@Test
	void workModeWordsCountriesAndRegionsAreNotCities() {
		assertThat(LocationLines.line(WorkMode.ONSITE, "Remote - India", CITIES)).isEqualTo(LocationLines.ANY);
		assertThat(LocationLines.line(WorkMode.HYBRID, "Hybrid - Pune", CITIES)).isEqualTo("open to relocating to Pune");
		assertThat(LocationLines.line(WorkMode.ONSITE, "Pan-India (Remote)", CITIES)).isEqualTo(LocationLines.ANY);
		assertThat(LocationLines.line(WorkMode.ONSITE, "United States", CITIES)).isEqualTo(LocationLines.ANY);
		assertThat(LocationLines.line(WorkMode.ONSITE, "EMEA / APAC", CITIES)).isEqualTo(LocationLines.ANY);
		assertThat(LocationLines.line(WorkMode.ONSITE, "On-site, Chennai", CITIES))
			.isEqualTo("open to relocating to Chennai");
	}

	@Test
	void aDelimiterOnlyLocationHasNoCity() {
		for (String location : new String[] { ",", "/", " - ", "()", "|" }) {
			assertThat(LocationLines.line(WorkMode.ONSITE, location, CITIES)).as(location).isEqualTo(LocationLines.ANY);
			assertThat(LocationLines.line(WorkMode.HYBRID, location, CITIES)).as(location).isEqualTo(LocationLines.ANY);
		}
	}

	@Test
	void onlyTheLinesThatFitTheWorkModeAndCityAreAllowed() {
		assertThat(LocationLines.allowed(WorkMode.ONSITE, "Pune", CITIES)).containsExactly("open to relocating to Pune");
		assertThat(LocationLines.allowed(WorkMode.REMOTE, "Anywhere", CITIES)).containsExactly("open to remote work");
		assertThat(LocationLines.allowed(WorkMode.UNKNOWN, "Kochi", CITIES))
			.containsExactly("open to remote, hybrid or on-site work");
		assertThat(LocationLines.allowed(WorkMode.ONSITE, "Kochi", CITIES))
			.containsExactly("happy to work from the Kochi office");
		assertThat(LocationLines.allowed(WorkMode.HYBRID, "Kochi / Bangalore", CITIES))
			.containsExactly("happy to work hybrid from Kochi", "happy to work hybrid from Bangalore");
	}

}
