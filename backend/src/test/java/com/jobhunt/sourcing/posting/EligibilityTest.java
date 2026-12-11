package com.jobhunt.sourcing.posting;

import static com.jobhunt.sourcing.DateSemantic.DATE_ONLY;
import static com.jobhunt.sourcing.DateSemantic.PUBLISHED;
import static com.jobhunt.sourcing.DateSemantic.UPDATED;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;

class EligibilityTest {

	/** 2026-11-03 08:00 IST. */
	private static final Instant RUN_START = Instant.parse("2026-11-03T02:30:00Z");

	private static final Instant EDGE = RUN_START.minus(Duration.ofHours(24));

	private static final Instant FIRST_SEEN = RUN_START.plusSeconds(60);

	@Test
	void publishedExactly24hBeforeTheRunIsEligibleAndOneMicrosecondEarlierIsNot() {
		assertThat(Eligibility.eligible(EDGE, PUBLISHED, FIRST_SEEN, RUN_START)).isTrue();
		assertThat(Eligibility.eligible(EDGE.minusNanos(1_000), PUBLISHED, FIRST_SEEN, RUN_START)).isFalse();
		assertThat(Eligibility.eligible(RUN_START.minus(Duration.ofHours(3)), PUBLISHED, FIRST_SEEN, RUN_START)).isTrue();
		assertThat(Eligibility.eligible(RUN_START.minus(Duration.ofHours(30)), PUBLISHED, FIRST_SEEN, RUN_START)).isFalse();
	}

	@Test
	void theEarlierOfPostedAndFirstSeenCounts() {
		// A posting first seen long ago is not made fresh by a recent date, and vice versa.
		assertThat(Eligibility.eligible(RUN_START, PUBLISHED, EDGE.minusSeconds(1), RUN_START)).isFalse();
		assertThat(Eligibility.eligible(RUN_START.plusSeconds(3600), PUBLISHED, FIRST_SEEN, RUN_START))
			.as("a future date leaves first_seen as the age")
			.isTrue();
	}

	@Test
	void withoutADateOnlyFirstSeenCounts() {
		assertThat(Eligibility.eligible(null, PUBLISHED, FIRST_SEEN, RUN_START)).isTrue();
		assertThat(Eligibility.eligible(null, PUBLISHED, EDGE.minusSeconds(1), RUN_START)).isFalse();
	}

	@Test
	void updatedDatesAreIgnored() {
		Instant fiveDaysOld = RUN_START.minus(Duration.ofDays(5));

		assertThat(Eligibility.eligible(fiveDaysOld, UPDATED, FIRST_SEEN, RUN_START)).isTrue();
		assertThat(Eligibility.eligible(RUN_START, UPDATED, EDGE.minusSeconds(1), RUN_START)).isFalse();
		assertThat(Eligibility.effectivePostedAt(fiveDaysOld, UPDATED)).isNull();
	}

	@Test
	void dateOnlyIsTheEndOfThatDayInIst() {
		// The run starts 2026-11-03 08:00 IST, so the edge is 2026-11-02 08:00 IST. Any time on 2026-11-02 IST reads
		// as 23:59:59.999999999 IST that day, which is after the edge.
		Instant nov2IstMidnight = Instant.parse("2026-11-01T18:30:00Z");
		assertThat(Eligibility.effectivePostedAt(nov2IstMidnight, DATE_ONLY))
			.isEqualTo(Instant.parse("2026-11-02T18:29:59.999999999Z"));
		assertThat(Eligibility.eligible(nov2IstMidnight, DATE_ONLY, FIRST_SEEN, RUN_START)).isTrue();

		// 2026-11-01 IST ends at 2026-11-01T18:29:59.999999999Z, before the edge.
		Instant nov1IstLate = Instant.parse("2026-11-01T18:29:00Z");
		assertThat(Eligibility.eligible(nov1IstLate, DATE_ONLY, FIRST_SEEN, RUN_START)).isFalse();
		assertThat(Eligibility.eligible(nov1IstLate, PUBLISHED, FIRST_SEEN, RUN_START))
			.as("the same instant as a published time is also stale")
			.isFalse();
	}

	@Test
	void dateOnlyAtTheEdgeDayBoundary() {
		// Run at 2026-11-03 00:00 IST: the edge is 2026-11-02 00:00 IST; a 2026-11-01 IST date ends just before it.
		Instant runAtIstMidnight = Instant.parse("2026-11-02T18:30:00Z");
		assertThat(Eligibility.eligible(Instant.parse("2026-11-01T06:00:00Z"), DATE_ONLY, runAtIstMidnight,
				runAtIstMidnight)).isFalse();
		assertThat(Eligibility.eligible(Instant.parse("2026-11-01T18:30:00Z"), DATE_ONLY, runAtIstMidnight,
				runAtIstMidnight)).isTrue();
	}

}
