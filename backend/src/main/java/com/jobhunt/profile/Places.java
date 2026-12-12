package com.jobhunt.profile;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * How place names are read: which are not cities (countries, regions, states and "anywhere"-style phrases, which drafts
 * never name as a city: a state such as "Kerala" never becomes "open to relocating to Kerala"), the work-mode words a
 * location may carry and the separators between its parts. Shared by the profile's {@code locations.base_city} check
 * and {@code drafting}'s location lines, so the two cannot disagree.
 */
public final class Places {

	/** Countries, regions and states, compared after {@link #words(String)}. */
	private static final Set<String> NOT_CITIES = Set.of("", "india", "kerala", "karnataka", "tamil nadu",
			"maharashtra", "telangana", "andhra pradesh", "delhi ncr", "ncr", "gujarat", "west bengal", "anywhere",
			"anywhere in india", "worldwide", "global", "united states", "usa", "us", "united kingdom", "uk",
			"europe", "eu", "emea", "apac", "asia", "asia pacific", "south asia", "north america", "latin america",
			"latam", "middle east", "gcc", "canada", "australia", "germany", "singapore", "uae", "multiple locations",
			"multiple cities", "various", "various locations", "any location");

	/** Work-mode words a location may carry ("Remote - India", "Hybrid - Pune", "Pan-India (Remote)"). */
	private static final Pattern MODE_WORDS = Pattern.compile(
			"(?<![\\p{L}\\p{N}])(pan[\\s-]*india|work[\\s-]*from[\\s-]*home|wfh|remote|hybrid|on[\\s-]*site|onsite|in[\\s-]*office)(?![\\p{L}\\p{N}])",
			Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

	/** What separates a location's parts: commas, slashes, bars, semicolons, brackets, or a spaced dash. */
	private static final Pattern PARTS = Pattern.compile("[,/|;()\\[\\]]|\\s+[-–—]+\\s*|\\s*[-–—]+\\s+|^[-–—]+|[-–—]+$");

	private Places() {
	}

	/**
	 * Whether {@code place} names one city: not {@link #notACity}, with no separator between parts (comma, slash, bar,
	 * semicolon, bracket, spaced dash) and no work-mode word (remote, hybrid, on-site…).
	 */
	public static boolean isOneCity(String place) {
		return !notACity(place) && !PARTS.matcher(place).find() && !MODE_WORDS.matcher(place).find();
	}

	/** {@code location} with each work-mode word replaced by a space. */
	public static String withoutWorkModeWords(String location) {
		return MODE_WORDS.matcher(location).replaceAll(" ");
	}

	/** {@code location} split at the separators between its parts; parts may be blank. */
	public static String[] parts(String location) {
		return PARTS.split(location);
	}

	/**
	 * Whether {@code place} is not a city to name: blank (or only punctuation), or a country, region or state,
	 * ignoring case, accents and punctuation.
	 */
	public static boolean notACity(String place) {
		return NOT_CITIES.contains(words(place));
	}

	/** Lower case, accents removed, every run of other than letters and digits one space, stripped. */
	public static String words(String value) {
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
