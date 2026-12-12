package com.jobhunt.drafting.engine;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import com.jobhunt.profile.Places;
import com.jobhunt.sourcing.WorkMode;

/**
 * The {@code {location_line}} rules, from the posting's work mode and location:
 * <ul>
 * <li>{@code REMOTE}: "open to remote work";</li>
 * <li>{@code HYBRID} in one of the profile's {@code locations.onsite_hybrid} cities, or in its
 * {@code locations.base_city}: "happy to work hybrid from &lt;city&gt;", the city as the profile spells it;</li>
 * <li>{@code ONSITE} in the profile's {@code locations.base_city}: "happy to work from the &lt;base city&gt; office", the
 * city as the profile spells it;</li>
 * <li>{@code ONSITE} elsewhere, or {@code HYBRID} outside the profile's cities and base city: "open to relocating to
 * &lt;city&gt;";</li>
 * <li>{@code UNKNOWN}, or no city to name: "open to remote, hybrid or on-site work".</li>
 * </ul>
 * Places are compared as whole words, ignoring case and accents, with the usual aliases (Bengaluru = Bangalore;
 * Cochin, Ernakulam, Infopark, Kakkanad = Kochi; Trivandrum, Technopark = Thiruvananthapuram). A country, region or
 * state ({@link Places#notACity}, such as "Kerala") is never named as the city. The city of "elsewhere" is the
 * location's first part (before a comma, slash, bracket or spaced dash) once work-mode words are removed, unless it is
 * a country, region or state.
 */
public final class LocationLines {

	public static final String REMOTE = "open to remote work";

	public static final String ANY = "open to remote, hybrid or on-site work";

	private static final Map<String, String> ALIASES = Map.ofEntries(Map.entry("bengaluru", "bangalore"),
			Map.entry("cochin", "kochi"), Map.entry("ernakulam", "kochi"), Map.entry("infopark", "kochi"),
			Map.entry("kakkanad", "kochi"), Map.entry("trivandrum", "thiruvananthapuram"),
			Map.entry("technopark", "thiruvananthapuram"), Map.entry("calicut", "kozhikode"),
			Map.entry("bombay", "mumbai"), Map.entry("gurugram", "gurgaon"));

	private LocationLines() {
	}

	public static String office(String city) {
		return "happy to work from the " + city + " office";
	}

	public static String hybridFrom(String city) {
		return "happy to work hybrid from " + city;
	}

	public static String relocatingTo(String city) {
		return "open to relocating to " + city;
	}

	/**
	 * The line for a posting.
	 * @param baseCity the profile's {@code locations.base_city}, a city (never a country, region or state)
	 */
	public static String line(WorkMode mode, String location, String baseCity, List<String> profileCities) {
		return switch (mode) {
			case REMOTE -> REMOTE;
			case HYBRID -> profileCity(location, profileCities).map(LocationLines::hybridFrom)
				.or(() -> baseCity(location, baseCity).map(LocationLines::hybridFrom))
				.or(() -> city(location, profileCities).map(LocationLines::relocatingTo))
				.orElse(ANY);
			case ONSITE -> baseCity(location, baseCity).map(LocationLines::office)
				.or(() -> city(location, profileCities).map(LocationLines::relocatingTo))
				.orElse(ANY);
			case UNKNOWN -> ANY;
		};
	}

	/**
	 * The lines a Claude answer may give for this posting: only those that fit its work mode and city. That is the
	 * posting's own line, and for a hybrid posting naming several of the profile's cities (or its base city), hybrid from
 * each of them.
	 */
	public static Set<String> allowed(WorkMode mode, String location, String baseCity, List<String> profileCities) {
		Set<String> lines = new LinkedHashSet<>();
		lines.add(line(mode, location, baseCity, profileCities));
		if (mode == WorkMode.HYBRID) {
			String text = canonical(location);
			profileCities.stream()
				.filter(city -> !Places.notACity(city))
				.filter(city -> names(text, canonical(city)))
				.forEach(city -> lines.add(hybridFrom(city.strip())));
			baseCity(location, baseCity).ifPresent(city -> lines.add(hybridFrom(city)));
		}
		return lines;
	}

	/** The base city, as the profile spells it, when the location names it. */
	private static Optional<String> baseCity(String location, String baseCity) {
		return Places.notACity(baseCity) || !names(canonical(location), canonical(baseCity)) ? Optional.empty()
				: Optional.of(baseCity.strip());
	}

	/** The first profile city (not a state) the location names, as the profile spells it. */
	static Optional<String> profileCity(String location, List<String> profileCities) {
		String text = canonical(location);
		return profileCities.stream()
			.filter(city -> !Places.notACity(city))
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
		return Arrays.stream(Places.parts(Places.withoutWorkModeWords(location)))
			.map(part -> part.strip().replaceAll("\\s+", " "))
			.filter(part -> !Places.notACity(part))
			.findFirst();
	}

	private static boolean names(String text, String phrase) {
		return !phrase.isEmpty() && (" " + text + " ").contains(" " + phrase + " ");
	}

	private static String canonical(String value) {
		return Arrays.stream(Places.words(value).split(" "))
			.map(word -> ALIASES.getOrDefault(word, word))
			.collect(Collectors.joining(" "));
	}

}
