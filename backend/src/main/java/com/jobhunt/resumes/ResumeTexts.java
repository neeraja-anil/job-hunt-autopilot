package com.jobhunt.resumes;

import java.util.Optional;

/**
 * The text an applicant tracking system reads from a stored resume (CAP-18): the PDF's text layer, extracted as plain
 * text in reading order. A stored file never changes (AD-6), so a version's text is extracted once and kept in memory.
 * Only the {@code resumes} module reads PDF bytes; other modules ask here.
 */
public interface ResumeTexts {

	/**
	 * The extracted text of the version with this hash. A PDF with no text layer (a scan, an image) or one that cannot
	 * be parsed reads as whatever text it yields, possibly none, as it would to an ATS.
	 * @return empty when there is no such version, or {@code hash} is not 64 lowercase hex characters
	 * @throws ResumeTextUnavailableException when the version's stored file is missing or no longer matches its hash
	 */
	Optional<String> text(String hash);

}
