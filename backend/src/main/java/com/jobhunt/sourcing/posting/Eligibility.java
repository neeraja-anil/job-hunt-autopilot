package com.jobhunt.sourcing.posting;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

import com.jobhunt.platform.Ist;
import com.jobhunt.sourcing.DateSemantic;

/**
 * 24h eligibility, decided once at insert (AD-4): eligible iff {@code min(posted_at, first_seen_at) >= runStart -
 * 24h}. For {@link DateSemantic#UPDATED} sources only {@code first_seen_at} counts; a {@link DateSemantic#DATE_ONLY}
 * date is read as the end of that day in IST.
 */
final class Eligibility {

	static final Duration WINDOW = Duration.ofHours(24);

	private Eligibility() {
	}

	static boolean eligible(Instant postedAt, DateSemantic semantic, Instant firstSeenAt, Instant runStart) {
		Instant age = firstSeenAt;
		Instant posted = effectivePostedAt(postedAt, semantic);
		if (posted != null && posted.isBefore(age)) {
			age = posted;
		}
		return !age.isBefore(runStart.minus(WINDOW));
	}

	/** The source date as eligibility reads it, or {@code null} when it does not count. */
	static Instant effectivePostedAt(Instant postedAt, DateSemantic semantic) {
		if (postedAt == null) {
			return null;
		}
		return switch (semantic) {
			case PUBLISHED -> postedAt;
			case UPDATED -> null;
			case DATE_ONLY -> LocalDate.ofInstant(postedAt, Ist.ZONE).atTime(LocalTime.MAX).atZone(Ist.ZONE).toInstant();
		};
	}

}
