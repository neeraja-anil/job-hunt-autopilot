package com.jobhunt.drafting.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.jobhunt.sourcing.WorkMode;
import org.junit.jupiter.api.Test;

/** The {@code {location_line}} rules (story 11, "Location lines" row; story 23, the base city rows). */
class LocationLinesTest {

	private static final List<String> CITIES = List.of("Kochi", "Bangalore", "Kerala");

	private static final String BASE = "Kochi";

	@Test
	void theFiveLines() {
		assertThat(LocationLines.line(WorkMode.REMOTE, "Anywhere", BASE, CITIES)).isEqualTo("open to remote work");
		assertThat(LocationLines.line(WorkMode.HYBRID, "Bangalore, Karnataka", BASE, CITIES))
			.isEqualTo("happy to work hybrid from Bangalore");
		assertThat(LocationLines.line(WorkMode.ONSITE, "Kochi, Kerala", BASE, CITIES))
			.isEqualTo("happy to work from the Kochi office");
		assertThat(LocationLines.line(WorkMode.ONSITE, "Pune, Maharashtra, India", BASE, CITIES))
			.isEqualTo("open to relocating to Pune");
		assertThat(LocationLines.line(WorkMode.UNKNOWN, "Kochi", BASE, CITIES))
			.isEqualTo("open to remote, hybrid or on-site work");
	}

	@Test
	void aliasesNameTheProfilesCity() {
		assertThat(LocationLines.line(WorkMode.HYBRID, "Bengaluru", BASE, CITIES)).isEqualTo("happy to work hybrid from Bangalore");
		assertThat(LocationLines.line(WorkMode.ONSITE, "Infopark, Kakkanad", BASE, CITIES))
			.isEqualTo("happy to work from the Kochi office");
		assertThat(LocationLines.line(WorkMode.ONSITE, "Bengaluru, India", BASE, CITIES))
			.isEqualTo("open to relocating to Bangalore");
		assertThat(LocationLines.line(WorkMode.ONSITE, "Bombay", "Mumbai", List.of()))
			.isEqualTo("happy to work from the Mumbai office");
		assertThat(LocationLines.line(WorkMode.ONSITE, "Quilon, Kerala", "Kollam", List.of()))
			.as("an alias the prefilter had and drafting did not")
			.isEqualTo("happy to work from the Kollam office");
	}

	@Test
	void hybridOutsideTheProfilesCitiesOrNoCityToName() {
		assertThat(LocationLines.line(WorkMode.HYBRID, "Thrissur, Kerala", BASE, CITIES))
			.isEqualTo("open to relocating to Thrissur");
		assertThat(LocationLines.line(WorkMode.HYBRID, "India", BASE, CITIES)).isEqualTo("open to remote, hybrid or on-site work");
		assertThat(LocationLines.line(WorkMode.ONSITE, "", BASE, CITIES)).isEqualTo("open to remote, hybrid or on-site work");
		assertThat(LocationLines.line(WorkMode.HYBRID, "Kerala", BASE, CITIES)).as("a state is not a city")
			.isEqualTo("open to remote, hybrid or on-site work");
	}

	@Test
	void workModeWordsCountriesAndRegionsAreNotCities() {
		assertThat(LocationLines.line(WorkMode.ONSITE, "Remote - India", BASE, CITIES)).isEqualTo(LocationLines.ANY);
		assertThat(LocationLines.line(WorkMode.HYBRID, "Hybrid - Pune", BASE, CITIES)).isEqualTo("open to relocating to Pune");
		assertThat(LocationLines.line(WorkMode.ONSITE, "Pan-India (Remote)", BASE, CITIES)).isEqualTo(LocationLines.ANY);
		assertThat(LocationLines.line(WorkMode.ONSITE, "United States", BASE, CITIES)).isEqualTo(LocationLines.ANY);
		assertThat(LocationLines.line(WorkMode.ONSITE, "EMEA / APAC", BASE, CITIES)).isEqualTo(LocationLines.ANY);
		assertThat(LocationLines.line(WorkMode.ONSITE, "On-site, Chennai", BASE, CITIES))
			.isEqualTo("open to relocating to Chennai");
	}

	@Test
	void aDelimiterOnlyLocationHasNoCity() {
		for (String location : new String[] { ",", "/", " - ", "()", "|" }) {
			assertThat(LocationLines.line(WorkMode.ONSITE, location, BASE, CITIES)).as(location).isEqualTo(LocationLines.ANY);
			assertThat(LocationLines.line(WorkMode.HYBRID, location, BASE, CITIES)).as(location).isEqualTo(LocationLines.ANY);
		}
	}

	@Test
	void onlyTheLinesThatFitTheWorkModeAndCityAreAllowed() {
		assertThat(LocationLines.allowed(WorkMode.ONSITE, "Pune", BASE, CITIES)).containsExactly("open to relocating to Pune");
		assertThat(LocationLines.allowed(WorkMode.REMOTE, "Anywhere", BASE, CITIES)).containsExactly("open to remote work");
		assertThat(LocationLines.allowed(WorkMode.UNKNOWN, "Kochi", BASE, CITIES))
			.containsExactly("open to remote, hybrid or on-site work");
		assertThat(LocationLines.allowed(WorkMode.ONSITE, "Kochi", BASE, CITIES))
			.containsExactly("happy to work from the Kochi office");
		assertThat(LocationLines.allowed(WorkMode.HYBRID, "Kochi / Bangalore", BASE, CITIES))
			.containsExactly("happy to work hybrid from Kochi", "happy to work hybrid from Bangalore");
	}

	@Test
	void anOnSitePostingInTheBaseCityGetsItsOffice() {
		assertThat(LocationLines.line(WorkMode.ONSITE, "Infopark, Kakkanad", "Kochi", CITIES))
			.as("same as before story 23")
			.isEqualTo("happy to work from the Kochi office");
		assertThat(LocationLines.line(WorkMode.ONSITE, "Pune, Maharashtra", "Pune", List.of("Pune", "Kochi")))
			.isEqualTo("happy to work from the Pune office");
		assertThat(LocationLines.line(WorkMode.ONSITE, "Kochi, Kerala", "Pune", List.of("Pune", "Kochi")))
			.as("another base, a Kochi job")
			.isEqualTo("open to relocating to Kochi");
		assertThat(LocationLines.line(WorkMode.ONSITE, "Kochi, Kerala", "Pune", List.of()))
			.isEqualTo("open to relocating to Kochi");
		assertThat(LocationLines.line(WorkMode.ONSITE, "Bangalore", "Bengaluru", List.of()))
			.as("an alias, named as the profile spells it")
			.isEqualTo("happy to work from the Bengaluru office");
		assertThat(LocationLines.line(WorkMode.ONSITE, "Cochin", " Kochi ", CITIES))
			.isEqualTo("happy to work from the Kochi office");
		assertThat(LocationLines.line(WorkMode.ONSITE, "Pune City", "Pune", List.of()))
			.as("whole words: the base city named in a longer place")
			.isEqualTo("happy to work from the Pune office");
		assertThat(LocationLines.line(WorkMode.ONSITE, "Punewala", "Pune", List.of()))
			.as("whole words only")
			.isEqualTo("open to relocating to Punewala");
	}

	@Test
	void aHybridPostingInTheBaseCityIsHybridFromItEvenWhenItIsNotListed() {
		assertThat(LocationLines.line(WorkMode.HYBRID, "Cochin, Kerala", "Kochi", List.of("Kerala")))
			.isEqualTo("happy to work hybrid from Kochi");
		assertThat(LocationLines.line(WorkMode.HYBRID, "Pune", "Pune", List.of())).isEqualTo("happy to work hybrid from Pune");
		assertThat(LocationLines.line(WorkMode.HYBRID, "Hybrid - Bangalore", "Kochi", List.of("Kerala")))
			.as("not the base city: relocating, as before")
			.isEqualTo("open to relocating to Bangalore");
		assertThat(LocationLines.allowed(WorkMode.HYBRID, "Bangalore / Kochi", "Kochi", List.of("Bangalore")))
			.containsExactly("happy to work hybrid from Bangalore", "happy to work hybrid from Kochi");
		assertThat(LocationLines.allowed(WorkMode.HYBRID, "Kochi", "Kochi", List.of("Kerala")))
			.containsExactly("happy to work hybrid from Kochi");
	}

	@Test
	void theBaseCityChangesOnlyTheOnSiteAndHybridLines() {
		assertThat(LocationLines.line(WorkMode.HYBRID, "Pune", "Pune", List.of("Pune")))
			.isEqualTo("happy to work hybrid from Pune");
		assertThat(LocationLines.line(WorkMode.REMOTE, "Pune", "Pune", List.of())).isEqualTo(LocationLines.REMOTE);
		assertThat(LocationLines.line(WorkMode.UNKNOWN, "Pune", "Pune", List.of())).isEqualTo(LocationLines.ANY);
	}

	@Test
	void claudeMayGiveTheBaseCitysOfficeOnlyForAnOnSitePostingThere() {
		assertThat(LocationLines.allowed(WorkMode.ONSITE, "Bangalore", "Bengaluru", List.of()))
			.containsExactly("happy to work from the Bengaluru office");
		assertThat(LocationLines.allowed(WorkMode.ONSITE, "Kochi", "Pune", List.of("Pune")))
			.containsExactly("open to relocating to Kochi");
	}

}
