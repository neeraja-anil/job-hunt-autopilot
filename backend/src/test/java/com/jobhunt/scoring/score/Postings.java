package com.jobhunt.scoring.score;

import java.util.List;
import java.util.UUID;

import com.jobhunt.sourcing.PostingForScoring;
import com.jobhunt.sourcing.WorkMode;

/** Builds {@link PostingForScoring} values for tests. */
record Postings(String title, String company, String location, WorkMode workMode, List<String> restrictions,
		String description, String salaryText) {

	static Postings posting() {
		return new Postings("Java Backend Developer", "Acme Software", "Kochi, Kerala", WorkMode.HYBRID, List.of(),
				"Spring Boot microservices, Kafka, PostgreSQL. 3-5 years.", null);
	}

	Postings title(String value) {
		return new Postings(value, company, location, workMode, restrictions, description, salaryText);
	}

	Postings company(String value) {
		return new Postings(title, value, location, workMode, restrictions, description, salaryText);
	}

	Postings at(WorkMode mode, String place, String... remoteRestrictions) {
		return new Postings(title, company, place, mode, List.of(remoteRestrictions), description, salaryText);
	}

	Postings description(String value) {
		return new Postings(title, company, location, workMode, restrictions, value, salaryText);
	}

	Postings salary(String value) {
		return new Postings(title, company, location, workMode, restrictions, description, value);
	}

	PostingForScoring build() {
		return new PostingForScoring(UUID.randomUUID(), title, company, location, workMode, restrictions, description,
				salaryText, 0, null);
	}

}
