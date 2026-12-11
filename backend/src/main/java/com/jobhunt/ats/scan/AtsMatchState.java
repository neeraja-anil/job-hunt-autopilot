package com.jobhunt.ats.scan;

/** What an ATS match could be made of. Only {@link #SCANNED} carries a score. */
enum AtsMatchState {

	/** Scored: the weighted match and each mentioned keyword, found or missing. */
	SCANNED,

	/** The posting has no description (a preliminary posting): attach one to scan. */
	NO_DESCRIPTION,

	/** No resume version has been uploaded: upload one to scan. */
	NO_RESUME,

	/** The description mentions none of the vocabulary's keywords, so there is nothing to score (never 0%). */
	NO_KNOWN_KEYWORDS,

	/** The resume PDF yields no letters (a scan or image with no text layer): an ATS would read nothing from it. */
	NO_RESUME_TEXT

}
