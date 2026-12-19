package com.jobhunt;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import com.jobhunt.platform.SettableClock;
import com.jobhunt.platform.llm.FakeLlmPort;
import com.jobhunt.profile.CandidateProfile;
import com.jobhunt.profile.CandidateProfile.Locations;
import com.jobhunt.profile.CandidateProfile.Thresholds;
import com.jobhunt.sourcing.CollectionReport;
import com.jobhunt.sourcing.CollectionReport.SourceResult;
import com.jobhunt.sourcing.PostingCollector;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * A candidate who is not the test profile's: the loaded test profile with {@code locations.base_city} {@value #CITY}
 * (also added to {@code locations.onsite_hybrid}), {@code availability} "{@value #AVAILABILITY}" and thresholds
 * prelim {@value #PRELIM} and full {@value #FULL}, so no test passes because a default is hard-coded. With the fakes
 * the profile-driven ITs need: a fixed clock, Claude as a fake with no key (the free engines), and a collector that
 * collects nothing. {@code ElsewhereDraftingIT} and {@code ElsewhereBandsIT} import only this and
 * {@link TestcontainersConfiguration}, so they share one Spring context.
 */
@TestConfiguration(proxyBeanMethods = false)
public class ElsewhereProfileConfig {

	public static final String CITY = "Pune";

	public static final String AVAILABILITY = "can join in 30 days";

	public static final int PRELIM = 50;

	public static final int FULL = 70;

	/** 2026-11-05 08:30 IST. */
	public static final Instant NOW = Instant.parse("2026-11-05T03:00:00Z");

	@Bean
	@Primary
	CandidateProfile elsewhereProfile(@Qualifier("candidateProfile") CandidateProfile loaded) {
		Locations locations = loaded.locations();
		List<String> places = new ArrayList<>(locations.onsiteHybrid());
		places.add(CITY);
		return new CandidateProfile(loaded.version(), loaded.facts(), loaded.searchTerms(), loaded.exclude(),
				loaded.experienceYears(), loaded.payFloorLpa(),
				new Locations(locations.remote(), places, locations.linkedinGeoIds(), CITY),
				new Thresholds(PRELIM, FULL), loaded.keywordScoring(), loaded.signature(), loaded.ats(), AVAILABILITY);
	}

	@Bean
	@Primary
	SettableClock settableClock() {
		return new SettableClock(NOW);
	}

	@Bean
	@Primary
	FakeLlmPort fakeLlmPort() {
		FakeLlmPort llm = new FakeLlmPort();
		llm.configured(false);
		return llm;
	}

	@Bean
	@Primary
	PostingCollector emptyCollector() {
		return runStart -> new CollectionReport(runStart,
				List.of(new SourceResult("jobicy", 0, 0, 0, 0, 0, 0, false, null)));
	}

}
