package com.jobhunt.profile.internal;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * The raw shape of {@code candidate-profile.yaml}, exactly the AD-12 schema in snake_case, plus the required
 * {@code availability} phrase and {@code locations.base_city}, and the optional {@code keyword_scoring} section,
 * {@code signature} lines, {@code ats} vocabulary and {@code locations.linkedin_geo_ids} map. Every component is
 * nullable here so that {@link CandidateProfileLoader} can report a missing key by name; the loader then maps the
 * validated document to the immutable public {@link com.jobhunt.profile.CandidateProfile}.
 */
record ProfileYaml(List<FactYaml> facts, List<String> searchTerms, ExcludeYaml exclude,
		ExperienceYaml experienceYears, BigDecimal payFloorLpa, LocationsYaml locations, ThresholdsYaml thresholds,
		KeywordScoringYaml keywordScoring, List<String> signature, AtsYaml ats, String availability) {

	record FactYaml(String id, String text) {
	}

	record ExcludeYaml(List<String> company, List<String> titleTerms, List<String> semantic) {
	}

	record ExperienceYaml(Integer min, Integer max) {
	}

	/** {@code linkedin_geo_ids} is optional; its values are YAML numbers or strings, checked by the loader. */
	record LocationsYaml(String remote, String baseCity, List<String> onsiteHybrid,
			Map<String, Object> linkedinGeoIds) {
	}

	record ThresholdsYaml(Integer prelim, Integer full) {
	}

	/** Optional, as is each of its lists. */
	record KeywordScoringYaml(List<String> skills, List<String> negativeTitleTerms, List<String> negativeUnlessJava) {
	}

	/** Optional; when present, {@code keywords} is required. */
	record AtsYaml(List<AtsKeywordYaml> keywords) {
	}

	/** {@code aliases} may be absent (read as none). */
	record AtsKeywordYaml(String term, List<String> aliases, Integer weight) {
	}

}
