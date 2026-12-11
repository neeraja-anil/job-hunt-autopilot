package com.jobhunt.tracking;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.EnumSet;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class ApplicationStatusTest {

	@Test
	void rejectedWithdrawnAndNoResponseAreTheTerminalStatuses() {
		assertThat(Arrays.stream(ApplicationStatus.values()).filter(ApplicationStatus::terminal))
			.containsExactlyInAnyOrder(ApplicationStatus.REJECTED, ApplicationStatus.WITHDRAWN,
					ApplicationStatus.NO_RESPONSE);
	}

	@ParameterizedTest
	@EnumSource(ApplicationStatus.class)
	void anyStatusMayChangeToEveryOtherButNotToItselfOrNothing(ApplicationStatus current) {
		EnumSet<ApplicationStatus> others = EnumSet.complementOf(EnumSet.of(current));

		assertThat(others).allSatisfy(next -> assertThat(current.canChangeTo(next)).as("%s -> %s", current, next)
			.isTrue());
		assertThat(current.canChangeTo(current)).isFalse();
		assertThat(current.canChangeTo(null)).isFalse();
	}

	@Test
	void appliedReferralRequestedAndReferredAwaitAReply() {
		assertThat(Arrays.stream(ApplicationStatus.values()).filter(ApplicationStatus::awaitingReply))
			.containsExactly(ApplicationStatus.APPLIED, ApplicationStatus.REFERRAL_REQUESTED, ApplicationStatus.REFERRED);
	}

	@Test
	void aReplyMovesOnlyAnApplicationAwaitingOneOrGivenUpOnToReplied() {
		assertThat(Arrays.stream(ApplicationStatus.values()).filter(ApplicationStatus::replyMovesToReplied))
			.containsExactly(ApplicationStatus.APPLIED, ApplicationStatus.REFERRAL_REQUESTED, ApplicationStatus.REFERRED,
					ApplicationStatus.NO_RESPONSE);
	}

	@Test
	void noResponseCanBeMovedOn() {
		assertThat(ApplicationStatus.NO_RESPONSE.canChangeTo(ApplicationStatus.INTERVIEWING)).isTrue();
	}

	@Test
	void labelsAreTheReadableNames() {
		assertThat(Arrays.stream(ApplicationStatus.values()).map(ApplicationStatus::label)).containsExactly("Applied",
				"Referral requested", "Referred", "Replied", "Interviewing", "Offer", "Rejected", "Withdrawn",
				"No response");
	}

}
