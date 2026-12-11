package com.jobhunt.scoring.score;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.jobhunt.profile.CandidateProfile;
import com.jobhunt.sourcing.CompanyNames;
import com.jobhunt.sourcing.PostingForScoring;
import com.jobhunt.sourcing.WorkMode;

/**
 * The deterministic profile prefilter (AD-10, AD-12), run before any Claude call. It drops only on rules the profile
 * states exactly; anything fuzzy is left to Claude. Rules, in order:
 * <ol>
 * <li>{@code exclude.company}: normalized company equality ("Example Tech Pvt Ltd" = "Example Tech").</li>
 * <li>{@code exclude.title_terms}: whole words, case-insensitive. A term edge that is a letter or digit must not touch
 * another letter or digit: "SAP" drops "SAP Consultant" but not "Sapient". An edge that is punctuation needs no
 * boundary: ".NET" matches "C#/.NET", "ASP.NET" and "VB.NET".</li>
 * <li>{@code pay_floor_lpa}: the stated maximum INR yearly pay (monthly × 12) is below the floor. Only the
 * {@code salary_text} format sourcing writes is read ("INR 400,000–600,000 per year", "up to INR 50,000 per month");
 * any other currency or period, a "from" amount, or other text keeps the posting.</li>
 * <li>Remote: {@code REMOTE} with restrictions, none of which includes India (India, Indian subcontinent, Asia,
 * APAC / Asia Pacific, South Asia, Worldwide, Anywhere, Global, as whole words, or exactly "IN").</li>
 * <li>On-site or hybrid: {@code ONSITE} or {@code HYBRID} whose location names none of
 * {@code locations.onsite_hybrid}, case-insensitive, with aliases (Bengaluru = Bangalore; Cochin, Ernakulam,
 * Infopark, Kakkanad = Kochi; Trivandrum, Technopark = Thiruvananthapuram; Calicut = Kozhikode; Alleppey = Alappuzha;
 * Trichur = Thrissur; Quilon = Kollam). Kerala in the list accepts any Kerala city, and a location naming only Kerala
 * (optionally with India) is accepted when the list has a Kerala city. A blank or vague location ("India", "Pan
 * India", "Multiple locations"…) is kept for Claude. {@code UNKNOWN} is never dropped on location.</li>
 * </ol>
 */
public final class Prefilter {

	private static final BigDecimal LAKH = BigDecimal.valueOf(100_000);

	private static final BigDecimal MONTHS = BigDecimal.valueOf(12);

	/** sourcing's {@code salary_text}: an optional "from" / "up to", INR, one amount or a range, then the period. */
	private static final Pattern INR_PAY = Pattern.compile(
			"(?i)^(from\\s+|up\\s+to\\s+)?INR\\s+(\\d[\\d,]*(?:\\.\\d+)?)(?:\\s*[–-]\\s*(\\d[\\d,]*(?:\\.\\d+)?))?\\s+per\\s+(year|month)$");

	/** Remote regions that include India, as normalized phrases. */
	static final List<String> INDIA_REGIONS = List.of("india", "indian subcontinent", "asia", "apac", "asia pacific",
			"south asia", "worldwide", "anywhere", "global");

	/** A restriction that, exactly, is India's country code. */
	static final String INDIA_CODE = "in";

	/** On-site or hybrid locations, normalized, that name no place to check; kept for Claude. */
	static final Set<String> VAGUE_LOCATIONS = Set.of("", "india", "pan india", "multiple locations", "multiple cities",
			"various", "various locations", "anywhere in india", "across india", "all india", "any location");

	/** Place aliases, normalized, to the canonical name the profile may use. */
	static final Map<String, String> PLACE_ALIASES = Map.ofEntries(Map.entry("bengaluru", "bangalore"),
			Map.entry("cochin", "kochi"), Map.entry("ernakulam", "kochi"), Map.entry("infopark", "kochi"),
			Map.entry("kakkanad", "kochi"), Map.entry("trivandrum", "thiruvananthapuram"),
			Map.entry("technopark", "thiruvananthapuram"), Map.entry("calicut", "kozhikode"),
			Map.entry("alleppey", "alappuzha"), Map.entry("trichur", "thrissur"), Map.entry("quilon", "kollam"));

	static final String KERALA = "kerala";

	/** Kerala's cities and districts, canonical names (after {@link #PLACE_ALIASES}). */
	static final Set<String> KERALA_CITIES = Set.of("kochi", "thiruvananthapuram", "kozhikode", "thrissur", "kollam",
			"kannur", "alappuzha", "kottayam", "palakkad", "malappuram", "kasaragod", "pathanamthitta", "idukki",
			"wayanad");

	private Prefilter() {
	}

	/** The rule that excludes the posting, as stored on its score row; empty when the posting goes to Claude. */
	public static Optional<String> exclusion(PostingForScoring posting, CandidateProfile profile) {
		return excludedCompany(posting, profile).or(() -> excludedTitleTerm(posting, profile))
			.or(() -> belowPayFloor(posting, profile))
			.or(() -> excludedRemote(posting))
			.or(() -> excludedPlace(posting, profile));
	}

	private static Optional<String> excludedCompany(PostingForScoring posting, CandidateProfile profile) {
		String company = CompanyNames.normalize(posting.company());
		return profile.exclude()
			.company()
			.stream()
			.filter(excluded -> !company.isEmpty() && company.equals(CompanyNames.normalize(excluded)))
			.findFirst()
			.map(excluded -> "exclude.company: " + excluded);
	}

	private static Optional<String> excludedTitleTerm(PostingForScoring posting, CandidateProfile profile) {
		return profile.exclude()
			.titleTerms()
			.stream()
			.filter(term -> !term.isBlank() && wholeWord(term).matcher(posting.title()).find())
			.findFirst()
			.map(term -> "exclude.title_terms: " + term);
	}

	/** The term, with a word boundary on each edge where the term itself starts or ends with a letter or digit. */
	static Pattern wholeWord(String term) {
		String stripped = term.strip();
		String before = Character.isLetterOrDigit(stripped.codePointAt(0)) ? "(?<![\\p{L}\\p{N}])" : "";
		String after = Character.isLetterOrDigit(stripped.codePointBefore(stripped.length())) ? "(?![\\p{L}\\p{N}])"
				: "";
		return Pattern.compile(before + Pattern.quote(stripped) + after,
				Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
	}

	private static Optional<String> belowPayFloor(PostingForScoring posting, CandidateProfile profile) {
		Optional<BigDecimal> max = maxYearlyInr(posting.salaryText());
		BigDecimal floor = profile.payFloorLpa().multiply(LAKH);
		return max.filter(amount -> amount.compareTo(floor) < 0)
			.map(amount -> "pay_floor_lpa: " + profile.payFloorLpa().stripTrailingZeros().toPlainString()
					+ " (stated maximum " + posting.salaryText().strip() + ")");
	}

	/** The stated maximum pay in INR per year, or empty when it is not stated in a form this rule reads. */
	static Optional<BigDecimal> maxYearlyInr(String salaryText) {
		if (salaryText == null) {
			return Optional.empty();
		}
		Matcher matcher = INR_PAY.matcher(salaryText.strip());
		if (!matcher.matches()) {
			return Optional.empty();
		}
		String qualifier = matcher.group(1) == null ? "" : matcher.group(1).strip().toLowerCase(Locale.ROOT);
		if (qualifier.equals("from")) {
			return Optional.empty();
		}
		String max = matcher.group(3) != null ? matcher.group(3) : matcher.group(2);
		BigDecimal amount = new BigDecimal(max.replace(",", ""));
		return Optional.of(matcher.group(4).equalsIgnoreCase("month") ? amount.multiply(MONTHS) : amount);
	}

	private static Optional<String> excludedRemote(PostingForScoring posting) {
		if (posting.workMode() != WorkMode.REMOTE) {
			return Optional.empty();
		}
		List<String> restrictions = posting.locationRestrictions().stream().filter(r -> !words(r).isBlank()).toList();
		if (restrictions.isEmpty() || restrictions.stream().anyMatch(Prefilter::includesIndia)) {
			return Optional.empty();
		}
		return Optional.of("locations.remote: restricted to " + String.join(", ", restrictions));
	}

	private static boolean includesIndia(String restriction) {
		String text = words(restriction);
		return text.equals(INDIA_CODE) || INDIA_REGIONS.stream().anyMatch(region -> names(text, region));
	}

	private static Optional<String> excludedPlace(PostingForScoring posting, CandidateProfile profile) {
		if (posting.workMode() != WorkMode.ONSITE && posting.workMode() != WorkMode.HYBRID) {
			return Optional.empty();
		}
		List<String> places = profile.locations().onsiteHybrid();
		if (VAGUE_LOCATIONS.contains(words(posting.location())) || accepted(posting.location(), places)) {
			return Optional.empty();
		}
		return Optional.of("locations.onsite_hybrid: " + posting.location().strip() + " is not in "
				+ String.join(", ", places));
	}

	/** Whether an on-site or hybrid location names one of the accepted places. */
	static boolean accepted(String location, List<String> places) {
		String text = canonical(location);
		boolean keralaOnly = names(text, KERALA)
				&& Arrays.stream(text.split(" ")).allMatch(word -> word.equals(KERALA) || word.equals("india"));
		for (String place : places) {
			String wanted = canonical(place);
			if (wanted.isBlank()) {
				continue;
			}
			if (names(text, wanted)) {
				return true;
			}
			if (wanted.equals(KERALA) && KERALA_CITIES.stream().anyMatch(city -> names(text, city))) {
				return true;
			}
			if (keralaOnly && KERALA_CITIES.contains(wanted)) {
				return true;
			}
		}
		return false;
	}

	/** Whether normalized {@code text} contains normalized {@code phrase} as whole words. */
	static boolean names(String text, String phrase) {
		return (" " + text + " ").contains(" " + phrase + " ");
	}

	/** {@link #words} with each alias replaced by its canonical place name. */
	static String canonical(String value) {
		return Arrays.stream(words(value).split(" "))
			.map(word -> PLACE_ALIASES.getOrDefault(word, word))
			.collect(Collectors.joining(" "));
	}

	/** Lower case, accents dropped, every run of non-letters and non-digits one space. */
	static String words(String value) {
		if (value == null) {
			return "";
		}
		return Normalizer.normalize(value, Normalizer.Form.NFKD)
			.replaceAll("\\p{M}+", "")
			.toLowerCase(Locale.ROOT)
			.replaceAll("[^\\p{L}\\p{N}]+", " ")
			.strip();
	}

}
