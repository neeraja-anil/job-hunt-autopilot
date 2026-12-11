package com.jobhunt.ats.scan;

/**
 * The resume-pipeline lens's five format checks, in its order, each with the lens's wording (the headings check is
 * looser than the lens's, story 19b).
 */
enum AtsFormatCheck {

	/**
	 * Summary, skills, experience and education each have a heading line, in any common wording and any case
	 * ({@link AtsFormatChecks#SECTIONS}).
	 */
	HEADINGS("Standard section headings extract (any common wording)"),

	/** A profile search term appears, as a whole term, in the first six lines. */
	TITLE_IN_HEADER("A target title appears in the header"),

	/** An email address appears anywhere. */
	EMAIL("Email present"),

	/** A phone number appears anywhere. */
	PHONE("Phone present"),

	/** An on-site or hybrid location from the profile appears, as a whole term, in the first six lines. */
	CITY_IN_HEADER("A target city appears in the header");

	private final String label;

	AtsFormatCheck(String label) {
		this.label = label;
	}

	String label() {
		return label;
	}

}
