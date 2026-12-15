package com.jobhunt.ats.scan;

import java.util.List;
import java.util.Objects;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A pasted description scanned against one resume version (CAP-18, the ATS scanner): story 18's keyword match plus
 * the lens's five format checks and its overall verdict. Holds nothing of the pasted text but the vocabulary terms and
 * dictionary skills it names.
 * @param skillGaps given for {@link AtsMatchState#SCANNED} and {@link AtsMatchState#NO_KNOWN_KEYWORDS} (CAP-20)
 * @param tailoring filled for {@link AtsMatchState#SCANNED} and {@link AtsMatchState#NO_KNOWN_KEYWORDS}, else
 * {@link Tailoring#NONE} (CAP-21)
 * @param checks empty for {@link AtsMatchState#NO_RESUME} and {@link AtsMatchState#NO_RESUME_TEXT}
 */
record AtsDescriptionScan(@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
		description = "SCANNED, NO_RESUME, NO_KNOWN_KEYWORDS or NO_RESUME_TEXT (never NO_DESCRIPTION: a blank description is a 400)") AtsMatchState state,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" }, pattern = "^[0-9a-f]{64}$",
				description = "The resume version scanned (the latest unless one was asked for); null when none is uploaded") String resumeHash,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "integer", "null" }, format = "int32", minimum = "0",
				maximum = "100",
				description = "Weight found ÷ weight the description mentions, in percent; null unless SCANNED") Integer score,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, description = "The score that passes") int passMark,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "boolean", "null" },
				description = "Keywords alone: score ≥ passMark; null unless SCANNED") Boolean pass,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "The keywords the description mentions, by weight (highest first) then term; empty unless SCANNED") List<AtsKeywordView> keywords,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "Skills from the built-in skill dictionary that the description names and the resume lacks, leaving out skills the ATS vocabulary matched in the description; most mentions first, then term. They do not affect the score. Empty when there is no description, no resume or no readable resume text") List<String> skillGaps,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = Tailoring.FIELD_DESCRIPTION) Tailoring tailoring,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "The five format checks on the resume's text, in order; empty when there is no resume or no readable text") List<AtsFormatCheckView> checks,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				description = "PASS when the score reaches passMark and every check passes, else NEEDS_WORK; null unless SCANNED") AtsVerdict verdict) {

	AtsDescriptionScan {
		keywords = List.copyOf(keywords);
		skillGaps = List.copyOf(skillGaps);
		Objects.requireNonNull(tailoring, "tailoring");
		checks = List.copyOf(checks);
	}

	static AtsDescriptionScan unscored(AtsMatchState state, String resumeHash, List<AtsFormatCheckView> checks) {
		return unscored(state, resumeHash, List.of(), Tailoring.NONE, checks);
	}

	static AtsDescriptionScan unscored(AtsMatchState state, String resumeHash, List<String> skillGaps,
			Tailoring tailoring, List<AtsFormatCheckView> checks) {
		return new AtsDescriptionScan(state, resumeHash, null, AtsVocabulary.PASS_MARK, null, List.of(), skillGaps,
				tailoring, checks, null);
	}

}
