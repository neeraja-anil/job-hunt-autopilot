package com.jobhunt.drafting.engine;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.jobhunt.sourcing.WorkMode;

/**
 * The {@code {location_line}} rules, from the posting's work mode and location:
 * <ul>
 * <li>{@code REMOTE}: "open to remote work";</li>
 * <li>{@code HYBRID} in one of the profile's {@code locations.onsite_hybrid} cities: "happy to work hybrid from
 * &lt;city&gt;", the city as the profile spells it;</li>
 * <li>{@code ONSITE} in Kochi: "happy to work from the Kochi office";</li>
 * <li>{@code ONSITE} elsewhere, or {@code HYBRID} outside the profile's cities: "open to relocating to &lt;city&gt;";</li>
 * <li>{@code UNKNOWN}, or no city to name: "open to remote, hybrid or on-site work".</li>
 * </ul>
 * Places are compared as whole words, ignoring case and accents, with the usual aliases (Bengaluru = Bangalore;
 * Cochin, Ernakulam, Infopark, Kakkanad = Kochi; Trivandrum, Technopark = Thiruvananthapuram). A state ("Kerala") is
 * never named as the city. The city of "elsewhere" is the location's first part (before a comma, slash, bracket or
 * spaced dash) once work-mode words are removed, unless it is a country, region or state.
 */
public final class LocationLines {

	public static final String REMOTE = "open to remote work";

	public static final String ANY = "open to remote, hybrid or on-site work";

	public static final String KOCHI_OFFICE = "happy to work from the Kochi office";

	private static final String KOCHI = "kochi";

	private static final Map<String, String> ALIASES = Map.ofEntries(Map.entry("bengaluru", "bangalore"),
			Map.entry("cochin", "kochi"), Map.entry("ernakulam", "kochi"), Map.entry("infopark", "kochi"),
			Map.entry("kakkanad", "kochi"), Map.entry("trivandrum", "thiruvananthapuram"),
			Map.entry("technopark", "thiruvananthapuram"), Map.entry("calicut", "kozhikode"),
			Map.entry("bombay", "mumbai"), Map.entry("gurugram", "gurgaon"));

	/** Countries, regions and states: never a city to name. */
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

	private LocationLines() {
	}

	public static String hybridFrom(String city) {
		return "happy to work hybrid from " + city;
	}

	public static String relocatingTo(String city) {
		return "open to relocating to " + city;
	}

	/** The line for a posting. */
	public static String line(WorkMode mode, String location, List<String> profileCities) {
		return switch (mode) {
			case REMOTE -> REMOTE;
			case HYBRID -> profileCity(location, profileCities).map(LocationLines::hybridFrom)
				.or(() -> city(location, profileCities).map(LocationLines::relocatingTo))
				.orElse(ANY);
			case ONSITE -> names(canonical(location), KOCHI) ? KOCHI_OFFICE
					: city(location, profileCities).map(LocationLines::relocatingTo).orElse(ANY);
			case UNKNOWN -> ANY;
		};
	}

	/**
	 * The lines a Claude answer may give for this posting: only those that fit its work mode and city. That is the
	 * posting's own line, and for a hybrid posting naming several of the profile's cities, hybrid from each of them.
	 */
	public static Set<String> allowed(WorkMode mode, String location, List<String> profileCities) {
		Set<String> lines = new LinkedHashSet<>();
		lines.add(line(mode, location, profileCities));
		if (mode == WorkMode.HYBRID) {
			String text = canonical(location);
			profileCities.stream()
				.filter(city -> !NOT_CITIES.contains(words(city)))
				.filter(city -> names(text, canonical(city)))
				.forEach(city -> lines.add(hybridFrom(city.strip())));
		}
		return lines;
	}

	/** The first profile city (not a state) the location names, as the profile spells it. */
	static Optional<String> profileCity(String location, List<String> profileCities) {
		String text = canonical(location);
		return profileCities.stream()
			.filter(city -> !NOT_CITIES.contains(words(city)))
			.filter(city -> names(text, canonical(city)))
			.map(String::strip)
			.findFirst();
	}

	/**
	 * The location's city: a profile city it names, else its first part (work-mode words removed) that is not a
	 * country, region or state; empty when there is none.
	 */
	static Optional<String> city(String location, List<String> profileCities) {
		Optional<String> known = profileCity(location, profileCities);
		if (known.isPresent() || location == null) {
			return known;
		}
		String withoutModes = MODE_WORDS.matcher(location).replaceAll(" ");
		return Arrays.stream(PARTS.split(withoutModes))
			.map(part -> part.strip().replaceAll("\\s+", " "))
			.filter(part -> !words(part).isEmpty() && !NOT_CITIES.contains(words(part)))
			.findFirst();
	}

	private static boolean names(String text, String phrase) {
		return !phrase.isEmpty() && (" " + text + " ").contains(" " + phrase + " ");
	}

	private static String canonical(String value) {
		return Arrays.stream(words(value).split(" "))
			.map(word -> ALIASES.getOrDefault(word, word))
			.collect(Collectors.joining(" "));
	}

	private static String words(String value) {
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
