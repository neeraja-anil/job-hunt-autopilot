package com.jobhunt.profile.internal;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import com.jobhunt.profile.CandidateProfile;
import com.jobhunt.profile.CandidateProfile.Ats;
import com.jobhunt.profile.CandidateProfile.AtsKeyword;
import com.jobhunt.profile.CandidateProfile.ExperienceRange;
import com.jobhunt.profile.CandidateProfile.Exclusions;
import com.jobhunt.profile.CandidateProfile.Fact;
import com.jobhunt.profile.CandidateProfile.KeywordScoring;
import com.jobhunt.profile.CandidateProfile.Locations;
import com.jobhunt.profile.CandidateProfile.RemoteScope;
import com.jobhunt.profile.CandidateProfile.Thresholds;
import com.jobhunt.profile.Places;
import com.jobhunt.profile.internal.ProfileYaml.AtsKeywordYaml;
import com.jobhunt.profile.internal.ProfileYaml.AtsYaml;
import com.jobhunt.profile.internal.ProfileYaml.ExcludeYaml;
import com.jobhunt.profile.internal.ProfileYaml.ExperienceYaml;
import com.jobhunt.profile.internal.ProfileYaml.FactYaml;
import com.jobhunt.profile.internal.ProfileYaml.KeywordScoringYaml;
import com.jobhunt.profile.internal.ProfileYaml.LocationsYaml;
import com.jobhunt.profile.internal.ProfileYaml.ThresholdsYaml;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonPointer;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.core.TokenStreamLocation;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.exc.UnrecognizedPropertyException;
import tools.jackson.dataformat.yaml.YAMLMapper;

/**
 * Reads and strictly validates {@code candidate-profile.yaml} (AD-12). Any problem throws
 * {@link InvalidCandidateProfileException} with a message that names the offending key, which fails startup.
 */
final class CandidateProfileLoader {

	private static final YAMLMapper YAML = YAMLMapper.builder()
		.propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
		.enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
		.enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
		.enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
		.disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
		.enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
		.build();

	/** "senior" and its abbreviations Sr, Sr. and Snr, as whole words. */
	private static final Pattern SENIOR = Pattern.compile("\\b(senior|sr|snr)\\b", Pattern.CASE_INSENSITIVE);

	/** Pay or CTC wording in a fact; facts feed drafts, and no draft may mention pay (AD-11). */
	private static final Pattern PAY_FIGURE = Pattern.compile(
			"\\b(lpa|ctc|salary|salaries|lakhs?|lacs?|crores?|inr|rs\\.?)\\b|₹|\\bper\\s+annum\\b",
			Pattern.CASE_INSENSITIVE);

	/** A LinkedIn geoId: 1–12 digits, no leading zero, so a typo is refused rather than becoming a wrong link. */
	private static final Pattern GEO_ID = Pattern.compile("[1-9][0-9]{0,11}");

	/** The repository's fictional example profile, which a new user copies; the real one is not in git. */
	static final String EXAMPLE = "config/candidate-profile.example.yaml";

	static final String PROFILE = "config/candidate-profile.yaml";

	private static final int MIN_SCORE = 0;

	private static final int MAX_SCORE = 100;

	private CandidateProfileLoader() {
	}

	static CandidateProfile load(Path path) {
		byte[] bytes;
		try {
			bytes = Files.readAllBytes(path);
		}
		catch (NoSuchFileException ex) {
			throw new InvalidCandidateProfileException(path, List.of("file not found: copy " + EXAMPLE + " to "
					+ PROFILE + " and edit it (or set jobhunt.profile.path to another file)"));
		}
		catch (IOException ex) {
			throw new InvalidCandidateProfileException(path, List.of("cannot be read: " + ex.getMessage()));
		}
		ProfileYaml document = parse(path, bytes);
		List<String> problems = new ArrayList<>();
		CandidateProfile profile = new Validator(problems).validate(document, sha256(bytes));
		if (!problems.isEmpty()) {
			throw new InvalidCandidateProfileException(path, problems);
		}
		return profile;
	}

	private static ProfileYaml parse(Path path, byte[] bytes) {
		try {
			JsonNode tree = YAML.readTree(bytes);
			if (tree == null || !tree.isObject()) {
				throw new InvalidCandidateProfileException(path,
						List.of("the file is empty or is not a mapping of the AD-12 keys"));
			}
			return YAML.treeToValue(tree, ProfileYaml.class);
		}
		catch (UnrecognizedPropertyException ex) {
			throw new InvalidCandidateProfileException(path, List.of("unknown key '" + keyPath(ex) + "'"));
		}
		catch (JacksonException ex) {
			String key = keyPath(ex);
			String where = key.isEmpty() ? "" : "problem at key '" + key + "': ";
			throw new InvalidCandidateProfileException(path,
					List.of(where + ex.getOriginalMessage() + position(ex)));
		}
	}

	/**
	 * {@code exclude.title_terms[2]}: from the YAML names Jackson recorded on its way to a binding error, or, for a
	 * syntax error such as a repeated key, from where the parser stood.
	 */
	private static String keyPath(JacksonException ex) {
		StringBuilder key = new StringBuilder();
		for (JacksonException.Reference reference : ex.getPath()) {
			if (reference.getPropertyName() != null) {
				appendName(key, reference.getPropertyName());
			}
			else if (reference.getIndex() >= 0) {
				key.append('[').append(reference.getIndex()).append(']');
			}
		}
		if (key.isEmpty() && ex instanceof StreamReadException read && read.processor() != null) {
			for (JsonPointer pointer = read.processor().streamReadContext().pathAsPointer(); pointer.length() > 0
					&& !pointer.matches(); pointer = pointer.tail()) {
				if (pointer.mayMatchElement()) {
					key.append('[').append(pointer.getMatchingIndex()).append(']');
				}
				else {
					appendName(key, pointer.getMatchingProperty());
				}
			}
		}
		return key.toString();
	}

	/** {@code " (line 12, column 3)"} when the parser knows where the error is, as for YAML syntax errors. */
	private static String position(JacksonException ex) {
		TokenStreamLocation location = ex.getLocation();
		if (location == null || location.getLineNr() < 1) {
			return "";
		}
		return " (line " + location.getLineNr() + ", column " + location.getColumnNr() + ")";
	}

	private static void appendName(StringBuilder key, String name) {
		if (!key.isEmpty()) {
			key.append('.');
		}
		key.append(name);
	}

	private static String sha256(byte[] bytes) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 is always available", ex);
		}
	}

	/** Collects every problem, each naming its key, then maps the document to the public profile. */
	private record Validator(List<String> problems) {

		CandidateProfile validate(ProfileYaml document, String version) {
			List<Fact> facts = facts(document.facts());
			List<String> searchTerms = strings(document.searchTerms(), "search_terms");
			if (document.searchTerms() != null && document.searchTerms().isEmpty()) {
				problems.add("key 'search_terms' must not be empty");
			}
			Exclusions exclude = exclude(document.exclude());
			ExperienceRange experience = experience(document.experienceYears());
			BigDecimal payFloor = payFloor(document.payFloorLpa());
			Locations locations = locations(document.locations());
			Thresholds thresholds = thresholds(document.thresholds());
			KeywordScoring keywordScoring = keywordScoring(document.keywordScoring());
			List<String> signature = signature(document.signature());
			Ats ats = ats(document.ats());
			String availability = availability(document.availability());
			if (!problems.isEmpty()) {
				return null;
			}
			return new CandidateProfile(version, facts, searchTerms, exclude, experience, payFloor, locations,
					thresholds, keywordScoring, signature, ats, availability);
		}

		/**
		 * The required availability phrase, stripped: one line of at most
		 * {@value CandidateProfile#MAX_AVAILABILITY_LENGTH} characters, with no pay or CTC wording and no braces (every
		 * application email must contain it, and its checks refuse both).
		 */
		private String availability(String value) {
			String phrase = text(value, "availability");
			if (phrase == null) {
				return null;
			}
			if (phrase.length() > CandidateProfile.MAX_AVAILABILITY_LENGTH) {
				problems.add("key 'availability' has " + phrase.length() + " characters; at most "
						+ CandidateProfile.MAX_AVAILABILITY_LENGTH + " are allowed");
			}
			if (phrase.contains("\n") || phrase.contains("\r")) {
				problems.add("key 'availability' must be one line");
			}
			if (PAY_FIGURE.matcher(phrase).find()) {
				problems.add("key 'availability' must not contain pay or CTC wording (every email says it)");
			}
			if (phrase.contains("{") || phrase.contains("}")) {
				problems.add("key 'availability' must not contain { or } (they mark the email's placeholders)");
			}
			return phrase;
		}

		/**
		 * The optional ATS vocabulary: an absent section is an empty one. Each entry needs a non-blank term, unique
		 * ignoring case, and a weight of 1, 2 or 3; its aliases may be absent (none) but none may be blank. A problem
		 * names the entry's key and, when it has one, its term.
		 */
		private Ats ats(AtsYaml section) {
			if (section == null) {
				return Ats.EMPTY;
			}
			if (missing(section.keywords(), "ats.keywords")) {
				return Ats.EMPTY;
			}
			List<AtsKeyword> keywords = new ArrayList<>();
			Set<String> terms = new HashSet<>();
			for (int i = 0; i < section.keywords().size(); i++) {
				String key = "ats.keywords[" + i + "]";
				AtsKeywordYaml entry = section.keywords().get(i);
				if (missing(entry, key)) {
					continue;
				}
				String term = text(entry.term(), key + ".term");
				String named = term == null ? "" : " (term '" + term + "')";
				if (term != null && !terms.add(term.toLowerCase(Locale.ROOT))) {
					problems.add("key '" + key + ".term' repeats the term '" + term + "' (terms are compared ignoring case)");
				}
				List<String> aliases = entry.aliases() == null ? List.of() : strings(entry.aliases(), key + ".aliases");
				Integer weight = entry.weight();
				boolean weightOk = false;
				if (weight == null) {
					problems.add("missing required key '" + key + ".weight'" + named);
				}
				else if (weight < AtsKeyword.NICE || weight > AtsKeyword.MUST_HAVE) {
					problems.add("key '" + key + ".weight'" + named + " must be 1, 2 or 3, not " + weight);
				}
				else {
					weightOk = true;
				}
				if (term != null && weightOk) {
					keywords.add(new AtsKeyword(term, aliases, weight));
				}
			}
			return new Ats(keywords);
		}

		/**
		 * The optional signature: absent or empty means none; otherwise non-blank lines, stripped, at most
		 * {@value CandidateProfile#MAX_SIGNATURE_LINES}, with no pay or CTC wording and no braces (it ends every application
		 * email, whose checks refuse both).
		 */
		private List<String> signature(List<String> lines) {
			if (lines == null) {
				return List.of();
			}
			if (lines.size() > CandidateProfile.MAX_SIGNATURE_LINES) {
				problems.add("key 'signature' has " + lines.size() + " lines; at most "
						+ CandidateProfile.MAX_SIGNATURE_LINES + " are allowed");
			}
			List<String> result = strings(lines, "signature");
			for (int i = 0; i < result.size(); i++) {
				if (result.get(i).contains("\n") || result.get(i).contains("\r")) {
					problems.add("key 'signature[" + i + "]' must be one line");
				}
				if (PAY_FIGURE.matcher(result.get(i)).find()) {
					problems.add("key 'signature[" + i + "]' must not contain pay or CTC wording (it ends every email)");
				}
				if (result.get(i).contains("{") || result.get(i).contains("}")) {
					problems.add("key 'signature[" + i + "]' must not contain { or } (they mark the email's placeholders)");
				}
			}
			return result;
		}

		/** The optional section: a missing section, or a missing list in it, takes the built-in default. */
		private KeywordScoring keywordScoring(KeywordScoringYaml section) {
			KeywordScoring defaults = KeywordScoring.DEFAULTS;
			if (section == null) {
				return defaults;
			}
			return new KeywordScoring(
					optionalStrings(section.skills(), "keyword_scoring.skills", defaults.skills()),
					optionalStrings(section.negativeTitleTerms(), "keyword_scoring.negative_title_terms",
							defaults.negativeTitleTerms()),
					optionalStrings(section.negativeUnlessJava(), "keyword_scoring.negative_unless_java",
							defaults.negativeUnlessJava()));
		}

		private List<String> optionalStrings(List<String> values, String key, List<String> defaults) {
			return values == null ? defaults : strings(values, key);
		}

		private List<Fact> facts(List<FactYaml> facts) {
			if (missing(facts, "facts")) {
				return List.of();
			}
			List<Fact> result = new ArrayList<>();
			Set<String> ids = new HashSet<>();
			for (int i = 0; i < facts.size(); i++) {
				String key = "facts[" + i + "]";
				FactYaml fact = facts.get(i);
				if (missing(fact, key)) {
					continue;
				}
				String id = text(fact.id(), key + ".id");
				String text = text(fact.text(), key + ".text");
				if (id != null && !ids.add(id)) {
					problems.add("key '" + key + ".id' repeats the id '" + id + "'");
				}
				if (text != null && PAY_FIGURE.matcher(text).find()) {
					problems.add("key '" + key + ".text' must not contain pay or CTC figures (facts feed drafts)");
				}
				if (id != null && text != null) {
					result.add(new Fact(id, text));
				}
			}
			return result;
		}

		private Exclusions exclude(ExcludeYaml exclude) {
			if (missing(exclude, "exclude")) {
				return null;
			}
			List<String> titleTerms = strings(exclude.titleTerms(), "exclude.title_terms");
			for (int i = 0; i < titleTerms.size(); i++) {
				if (SENIOR.matcher(titleTerms.get(i)).find()) {
					problems.add("key 'exclude.title_terms[" + i + "]' must not contain \"senior\" (or Sr, Snr): senior titles"
							+ " are searched, and scoring judges the experience asked for");
				}
			}
			return new Exclusions(strings(exclude.company(), "exclude.company"), titleTerms,
					strings(exclude.semantic(), "exclude.semantic"));
		}

		private ExperienceRange experience(ExperienceYaml experience) {
			if (missing(experience, "experience_years")) {
				return null;
			}
			boolean minPresent = !missing(experience.min(), "experience_years.min");
			boolean maxPresent = !missing(experience.max(), "experience_years.max");
			if (!minPresent || !maxPresent) {
				return null;
			}
			if (experience.min() < 0) {
				problems.add("key 'experience_years.min' must not be negative");
			}
			if (experience.min() > experience.max()) {
				problems.add("key 'experience_years' has min (" + experience.min() + ") greater than max ("
						+ experience.max() + ")");
			}
			return new ExperienceRange(experience.min(), experience.max());
		}

		private BigDecimal payFloor(BigDecimal payFloor) {
			if (missing(payFloor, "pay_floor_lpa")) {
				return null;
			}
			if (payFloor.signum() < 0) {
				problems.add("key 'pay_floor_lpa' must not be negative");
			}
			return payFloor;
		}

		private Locations locations(LocationsYaml locations) {
			if (missing(locations, "locations")) {
				return null;
			}
			RemoteScope remote = null;
			if (!missing(locations.remote(), "locations.remote")) {
				if ("any".equals(locations.remote().strip().toLowerCase(Locale.ROOT))) {
					remote = RemoteScope.ANY;
				}
				else {
					problems.add("key 'locations.remote' must be 'any', not '" + locations.remote() + "'");
				}
			}
			String baseCity = text(locations.baseCity(), "locations.base_city");
			if (baseCity != null) {
				baseCity = baseCity.replaceAll("\\s+", " ");
				if (Places.notACity(baseCity)) {
					problems.add("key 'locations.base_city' must be a city, not a country, region or state ('" + baseCity
							+ "')");
				}
				else if (!Places.isOneCity(baseCity)) {
					problems.add("key 'locations.base_city' must be one city, e.g. Kochi, with no commas, slashes, bars,"
							+ " semicolons, brackets or work-mode words such as remote or hybrid ('" + baseCity + "')");
				}
			}
			List<String> onsiteHybrid = strings(locations.onsiteHybrid(), "locations.onsite_hybrid");
			Map<String, String> geoIds = linkedinGeoIds(locations.linkedinGeoIds(), onsiteHybrid);
			return remote == null || baseCity == null ? null : new Locations(remote, onsiteHybrid, geoIds, baseCity);
		}

		/**
		 * The optional {@code locations.linkedin_geo_ids} map: absent means none. Each key must be one of
		 * {@code onsiteHybrid}'s entries exactly, and each value 1–12 digits with no leading zero (a YAML number or a quoted string).
		 */
		private Map<String, String> linkedinGeoIds(Map<String, Object> geoIds, List<String> onsiteHybrid) {
			Map<String, String> result = new LinkedHashMap<>();
			if (geoIds == null) {
				return result;
			}
			for (Map.Entry<String, Object> entry : geoIds.entrySet()) {
				String key = "locations.linkedin_geo_ids." + entry.getKey();
				boolean known = onsiteHybrid.contains(entry.getKey());
				if (!known) {
					problems.add("key '" + key + "' is not one of locations.onsite_hybrid's entries " + onsiteHybrid);
				}
				Object value = entry.getValue();
				String id = value instanceof String || value instanceof Integer || value instanceof Long
						|| value instanceof BigInteger ? value.toString().strip() : null;
				if (id == null || !GEO_ID.matcher(id).matches()) {
					problems.add("key '" + key + "' must be a LinkedIn geoId of 1–12 digits, no leading zero, not '" + value + "'");
				}
				else if (known) {
					result.put(entry.getKey(), id);
				}
			}
			return result;
		}

		private Thresholds thresholds(ThresholdsYaml thresholds) {
			if (missing(thresholds, "thresholds")) {
				return null;
			}
			Integer prelim = score(thresholds.prelim(), "thresholds.prelim");
			Integer full = score(thresholds.full(), "thresholds.full");
			return prelim == null || full == null ? null : new Thresholds(prelim, full);
		}

		private Integer score(Integer value, String key) {
			if (missing(value, key)) {
				return null;
			}
			if (value < MIN_SCORE || value > MAX_SCORE) {
				problems.add("key '" + key + "' must be between " + MIN_SCORE + " and " + MAX_SCORE + ", not " + value);
			}
			return value;
		}

		/** A list of non-blank strings, stripped. A missing list is reported and read as empty. */
		private List<String> strings(List<String> values, String key) {
			if (missing(values, key)) {
				return List.of();
			}
			List<String> result = new ArrayList<>();
			for (int i = 0; i < values.size(); i++) {
				String value = text(values.get(i), key + "[" + i + "]");
				if (value != null) {
					result.add(value);
				}
			}
			return result;
		}

		private String text(String value, String key) {
			if (missing(value, key)) {
				return null;
			}
			if (value.isBlank()) {
				problems.add("key '" + key + "' must not be blank");
				return null;
			}
			return value.strip();
		}

		private boolean missing(Object value, String key) {
			if (value == null) {
				problems.add("missing required key '" + key + "'");
				return true;
			}
			return false;
		}

	}

}
