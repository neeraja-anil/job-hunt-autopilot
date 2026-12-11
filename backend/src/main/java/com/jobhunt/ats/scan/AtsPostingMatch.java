package com.jobhunt.ats.scan;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A posting's ATS match against one resume version (CAP-18).
 * @param keywords empty unless {@link AtsMatchState#SCANNED}
 */
record AtsPostingMatch(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) AtsMatchState state,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" }, pattern = "^[0-9a-f]{64}$",
				description = "The resume version scanned (the latest unless one was asked for); null when none is uploaded") String resumeHash,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "integer", "null" }, format = "int32", minimum = "0",
				maximum = "100",
				description = "Weight found ÷ weight the description mentions, in percent; null unless SCANNED") Integer score,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, description = "The score that passes") int passMark,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "boolean", "null" },
				description = "score ≥ passMark; null unless SCANNED") Boolean pass,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "The keywords the description mentions, by weight (highest first) then term; empty unless SCANNED") List<AtsKeywordView> keywords) {

	AtsPostingMatch {
		keywords = List.copyOf(keywords);
	}

	static AtsPostingMatch unscored(AtsMatchState state, String resumeHash) {
		return new AtsPostingMatch(state, resumeHash, null, AtsVocabulary.PASS_MARK, null, List.of());
	}

}
