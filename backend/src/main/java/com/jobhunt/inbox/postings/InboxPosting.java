package com.jobhunt.inbox.postings;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import com.jobhunt.scoring.ScoreKind;
import com.jobhunt.scoring.ScoringEngine;
import com.jobhunt.sourcing.DropReason;
import com.jobhunt.sourcing.Stage;
import com.jobhunt.sourcing.WorkMode;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A posting as every morning-view list shows it, with its times in IST.
 * @param salaryText the stated pay, or {@code null} when not stated
 * @param postedAt the source's posting date, at the IST offset; {@code null} when it gave none
 * @param firstSeenAt when the posting was first stored, at the IST offset
 * @param dropReason why it is dropped; {@code null} unless {@code DROPPED}
 * @param score 0 to 100; {@code null} when it has none
 * @param scoreKind {@code FULL} or {@code PRELIM} (preliminary); {@code null} when it has no score
 * @param scoreEngine {@code CLAUDE} or {@code KEYWORD} (the free keyword score); {@code null} when it has no score
 * @param scoreBand the score's band against the profile's threshold for its kind (CAP-17); {@code null} when it has
 * no score
 * @param summary the engine's one-line summary; {@code null} when it has none
 * @param awaitingScore the user restored it and it is {@code NEW}, waiting for a Run to score it
 * @param userRestored its current decision was the user's Restore, not the threshold
 * @param disqualifier the exclusion the engine found (Claude: a semantic rule; keyword: a negative title term);
 * {@code null} when none
 * @param prefilterRule the profile rule that excluded it before any engine scored it; {@code null} when none
 * @param credits one per source of the posting (AD-15), first seen first
 * @param contactCount hiring contacts recorded for the posting
 * @param contactsNotFound the user marked that no contact could be found
 */
public record InboxPosting(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String title,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String company,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String location,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) WorkMode workMode,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				description = "The stated pay; null when not stated") String salaryText,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" }, format = "date-time",
				description = "In IST; null when the source gave no date") OffsetDateTime postedAt,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "2026-11-04T05:31:12+05:30") OffsetDateTime firstSeenAt,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Stage stage,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				allowableValues = { "EXCLUDED", "BELOW_THRESHOLD", "STALE", "USER_DISMISSED" },
				description = "Why the posting is dropped; null unless DROPPED") DropReason dropReason,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "integer", "null" }, format = "int32",
				description = "0 to 100; null when the posting has no score") Integer score,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				allowableValues = { "PRELIM", "FULL" },
				description = "FULL, or PRELIM for a preliminary score; null when the posting has no score") ScoreKind scoreKind,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				allowableValues = { "CLAUDE", "KEYWORD" },
				description = "The engine that scored it: CLAUDE, or KEYWORD for the free keyword score; null when the posting has no score") ScoringEngine scoreEngine,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				allowableValues = { "STRONG", "BORDERLINE", "BELOW" },
				description = "The score against the profile's threshold for its kind: STRONG at the threshold + 20 or more, BORDERLINE from the threshold to + 19, BELOW under it; null when the posting has no score") ScoreBand scoreBand,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				description = "The scoring engine's one-line summary; null when the posting has none") String summary,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "Restored by the user and NEW, waiting for a Run to score it") boolean awaitingScore,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "The current decision was the user's Restore, not the threshold") boolean userRestored,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				description = "The exclusion the scoring engine found (Claude: a semantic rule; keyword: a negative title term); null when none") String disqualifier,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				description = "The profile rule that excluded the posting before any scoring engine; null when none") String prefilterRule,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<InboxCredit> credits,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "Hiring contacts recorded for the posting") int contactCount,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "The user marked that no contact could be found") boolean contactsNotFound) {
}
