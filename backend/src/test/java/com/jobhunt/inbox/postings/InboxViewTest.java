package com.jobhunt.inbox.postings;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import com.jobhunt.scoring.ScoreKind;
import com.jobhunt.scoring.ScoringEngine;
import com.jobhunt.sourcing.Stage;
import com.jobhunt.sourcing.WorkMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class InboxViewTest {

	private static final Instant NOW = Instant.parse("2026-11-04T03:00:00Z");

	@ParameterizedTest
	@CsvSource({ "today,TODAY,24", "week,WEEK,168", "below,BELOW,168", "dismissed,DISMISSED,168" })
	void eachViewHasItsParameterAndWindow(String param, InboxView view, int hours) {
		assertThat(InboxView.parse(param)).contains(view);
		assertThat(view.param()).isEqualTo(param);
		assertThat(view.since(NOW)).isEqualTo(NOW.minus(Duration.ofHours(hours)));
	}

	@Test
	void unknownOrDifferentlyCasedParametersAreNoView() {
		assertThat(InboxView.parse("TODAY")).isEmpty();
		assertThat(InboxView.parse("month")).isEmpty();
		assertThat(InboxView.parse(null)).isEmpty();
	}

	@Test
	void listsSortByScoreHighestFirstThenNewestFirstSeenWithUnscoredLast() {
		InboxPosting low = posting(31, 1);
		InboxPosting highOlder = posting(82, 5);
		InboxPosting highNewer = posting(82, 2);
		InboxPosting unscored = posting(null, 0);
		InboxPosting middle = posting(55, 10);

		List<InboxPosting> sorted = List.of(low, unscored, highOlder, middle, highNewer)
			.stream()
			.sorted(InboxView.ORDER)
			.toList();

		assertThat(sorted).containsExactly(highNewer, highOlder, middle, low, unscored);
	}

	@Test
	void firstSeenOrderComparesInstantsWhateverTheOffset() {
		InboxPosting ist = posting(70, 3);
		InboxPosting utcNewer = new InboxPosting(UUID.randomUUID(), "t", "c", "l", WorkMode.REMOTE, null, null,
				NOW.minus(Duration.ofHours(1)).atOffset(ZoneOffset.UTC), Stage.SCORED, null, 70, ScoreKind.FULL,
				ScoringEngine.CLAUDE, ScoreBand.BORDERLINE, "s", false, false, null, null, List.of(), 0, false);

		assertThat(List.of(ist, utcNewer).stream().sorted(InboxView.ORDER).toList()).containsExactly(utcNewer, ist);
	}

	private static InboxPosting posting(Integer score, int hoursAgo) {
		OffsetDateTime firstSeen = NOW.minus(Duration.ofHours(hoursAgo)).atOffset(ZoneOffset.ofHoursMinutes(5, 30));
		return new InboxPosting(UUID.randomUUID(), "Java Developer", "Nuvento", "Kochi", WorkMode.HYBRID, null, null,
				firstSeen, Stage.SCORED, null, score, score == null ? null : ScoreKind.FULL,
				score == null ? null : ScoringEngine.KEYWORD, null, null, false, false, null, null, List.of(), 0, false);
	}

}
