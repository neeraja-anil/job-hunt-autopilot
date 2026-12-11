package com.jobhunt.drafting.engine;

import java.util.Locale;
import java.util.Map;

/** How a source is named in "(posted on …)": its display name, or its stored name with a capital first letter. */
public final class SourceLabels {

	private static final Map<String, String> LABELS = Map.ofEntries(Map.entry("himalayas", "Himalayas"),
			Map.entry("jobicy", "Jobicy"), Map.entry("infopark", "Infopark Kochi"), Map.entry("linkedin", "LinkedIn"),
			Map.entry("naukri", "Naukri"), Map.entry("indeed", "Indeed"), Map.entry("greenhouse", "Greenhouse"),
			Map.entry("lever", "Lever"), Map.entry("ashby", "Ashby"), Map.entry("workable", "Workable"),
			Map.entry("wellfound", "Wellfound"), Map.entry("instahyre", "Instahyre"), Map.entry("cutshort", "Cutshort"));

	private SourceLabels() {
	}

	public static String label(String sourceName) {
		String name = sourceName.strip();
		String known = LABELS.get(name.toLowerCase(Locale.ROOT));
		if (known != null) {
			return known;
		}
		return name.isEmpty() ? name : name.substring(0, 1).toUpperCase(Locale.ROOT) + name.substring(1);
	}

	/** {@code " (posted on <label>)"}, or empty when there is no source. */
	public static String postedOn(String sourceName) {
		return sourceName == null || sourceName.isBlank() ? "" : " (posted on " + label(sourceName) + ")";
	}

}
