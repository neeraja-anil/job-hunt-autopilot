package com.jobhunt.profile;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * How place names are read: which are not cities (countries, regions, states and "anywhere"-style phrases, which drafts
 * never name as a city: a state such as "Kerala" never becomes "open to relocating to Kerala"), the work-mode words a
 * location may carry, the separators between its parts, and the place aliases ({@link #canonical}). Shared by the
 * profile's {@code locations.base_city} check, {@code scoring}'s prefilter and {@code drafting}'s location lines, so
 * they cannot disagree.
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

	/**
	 * Place aliases, each one word after {@link #words(String)}, to the canonical name a profile may use: other
	 * spellings (Bengaluru, Cochin, Trivandrum, Calicut, Alleppey, Trichur, Quilon, Bombay, Gurugram, Madras, Calcutta,
	 * Poona, Mysore, Mangalore, Baroda, Vizag, Trichy, Pondicherry) and well-known office areas (Infopark, Kakkanad,
	 * Ernakulam, Technopark, Whitefield, Hinjewadi, Gachibowli, Madhapur).
	 */
	private static final Map<String, String> ALIASES = Map.ofEntries(Map.entry("bengaluru", "bangalore"),
			Map.entry("whitefield", "bangalore"), Map.entry("cochin", "kochi"), Map.entry("ernakulam", "kochi"),
			Map.entry("infopark", "kochi"), Map.entry("kakkanad", "kochi"),
			Map.entry("trivandrum", "thiruvananthapuram"), Map.entry("technopark", "thiruvananthapuram"),
			Map.entry("calicut", "kozhikode"), Map.entry("alleppey", "alappuzha"), Map.entry("trichur", "thrissur"),
			Map.entry("quilon", "kollam"), Map.entry("bombay", "mumbai"), Map.entry("gurugram", "gurgaon"),
			Map.entry("madras", "chennai"), Map.entry("calcutta", "kolkata"), Map.entry("poona", "pune"),
			Map.entry("hinjewadi", "pune"), Map.entry("hinjawadi", "pune"), Map.entry("mysore", "mysuru"),
			Map.entry("mangalore", "mangaluru"), Map.entry("baroda", "vadodara"),
			Map.entry("gachibowli", "hyderabad"), Map.entry("madhapur", "hyderabad"),
			Map.entry("vizag", "visakhapatnam"), Map.entry("trichy", "tiruchirappalli"),
			Map.entry("pondicherry", "puducherry"));

	private Places() {
	}

	/**
	 * {@link #words(String)} with each word that is an alias replaced by its canonical place name, so "Infopark,
	 * Kakkanad" reads "kochi kochi" and "Bombay" reads "mumbai". Compare both sides this way, as whole words.
	 */
	public static String canonical(String value) {
		return Arrays.stream(words(value).split(" "))
			.map(word -> ALIASES.getOrDefault(word, word))
			.collect(Collectors.joining(" "));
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
