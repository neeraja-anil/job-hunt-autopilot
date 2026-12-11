package com.jobhunt.sourcing.watchlist;

import java.util.Set;
import java.util.stream.Collectors;

import com.jobhunt.profile.CandidateProfile;
import com.jobhunt.sourcing.CompanyNames;

import org.springframework.stereotype.Component;

/**
 * The profile's excluded companies ({@code exclude.company}), compared normalized ({@link CompanyNames#normalize}):
 * such a company is never added to the watch list, proposed or probed.
 */
@Component
class ExcludedCompanies {

	private final Set<String> normalized;

	ExcludedCompanies(CandidateProfile profile) {
		this.normalized = profile.exclude()
			.company()
			.stream()
			.map(CompanyNames::normalize)
			.filter(name -> !name.isEmpty())
			.collect(Collectors.toUnmodifiableSet());
	}

	boolean excluded(String company) {
		return company != null && normalized.contains(CompanyNames.normalize(company));
	}

}
