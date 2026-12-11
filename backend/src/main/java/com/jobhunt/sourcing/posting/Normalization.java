package com.jobhunt.sourcing.posting;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * The cross-source dedupe key (AD-17): company, title and location, each lower-cased, with accents, punctuation
 * dropped and whitespace collapsed; company names also lose trailing legal suffixes (Inc, Ltd, Pvt Ltd, LLC…). The
 * location includes the posting's location restrictions, so a US-only and an India-only remote role stay apart.
 * <p>
 * Apostrophes vanish ("Women's" → "womens"); every other punctuation mark or symbol separates words ("Front-End" →
 * "front end", "Sr. Engineer" → "sr engineer"). {@code +} and {@code #} are kept, so "C++" and "C#" stay distinct.
 */
public final class Normalization {

	/** Trailing company-name tokens that say nothing about which company it is. */
	private static final Set<String> COMPANY_SUFFIXES = Set.of("inc", "incorporated", "llc", "llp", "ltd", "limited",
			"pvt", "private", "pte", "plc", "gmbh", "corp", "corporation", "co");

	private Normalization() {
	}

	static String text(String value) {
		if (value == null) {
			return "";
		}
		String folded = Normalizer.normalize(value, Normalizer.Form.NFKD)
			.replaceAll("\\p{M}+", "")
			.toLowerCase(Locale.ROOT);
		return folded.replaceAll("['’‘`]", "")
			.replaceAll("[^\\p{L}\\p{N}+#]+", " ")
			.strip();
	}

	public static String company(String value) {
		List<String> words = new ArrayList<>(Arrays.asList(text(value).split(" ")));
		while (words.size() > 1 && COMPANY_SUFFIXES.contains(words.getLast())) {
			words.removeLast();
		}
		return String.join(" ", words);
	}

	static String title(String value) {
		return text(value);
	}

	/**
	 * The location, then its restrictions normalized, deduplicated and sorted, each after {@code " | "} (which
	 * {@link #text} never produces): "Remote" with ["Sri Lanka", "India"] is {@code "remote | india | sri lanka"}. No
	 * restrictions: the location alone.
	 */
	static String location(String value, List<String> restrictions) {
		Set<String> sorted = new TreeSet<>();
		for (String restriction : restrictions) {
			String normalized = text(restriction);
			if (!normalized.isEmpty()) {
				sorted.add(normalized);
			}
		}
		StringBuilder key = new StringBuilder(text(value));
		sorted.forEach(restriction -> key.append(" | ").append(restriction));
		return key.toString();
	}

}
