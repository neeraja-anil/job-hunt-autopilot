package com.jobhunt.contacts.store;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumSet;

import com.jobhunt.contacts.ReferralProgress;
import com.jobhunt.contacts.ReferralState;
import org.junit.jupiter.api.Test;

/** How far a posting's referral candidates have got, the furthest of them winning (the tracker's badge and filter). */
class ReferralCandidateStoreTest {

	@Test
	void eachStateAloneHasItsProgress() {
		assertThat(progress(ReferralState.PICKED)).isEqualTo(ReferralProgress.PICKED);
		assertThat(progress(ReferralState.NOTE_SENT)).isEqualTo(ReferralProgress.REQUESTED);
		assertThat(progress(ReferralState.CONNECTED)).isEqualTo(ReferralProgress.REQUESTED);
		assertThat(progress(ReferralState.MESSAGE_SENT)).isEqualTo(ReferralProgress.REQUESTED);
		assertThat(progress(ReferralState.REFERRED)).isEqualTo(ReferralProgress.REFERRED);
		assertThat(progress(ReferralState.DECLINED)).isEqualTo(ReferralProgress.DECLINED);
	}

	@Test
	void theFurthestCandidateWins() {
		assertThat(progress(ReferralState.REFERRED, ReferralState.MESSAGE_SENT, ReferralState.PICKED,
				ReferralState.DECLINED))
			.isEqualTo(ReferralProgress.REFERRED);
		assertThat(progress(ReferralState.CONNECTED, ReferralState.DECLINED)).isEqualTo(ReferralProgress.REQUESTED);
		assertThat(progress(ReferralState.NOTE_SENT, ReferralState.PICKED)).isEqualTo(ReferralProgress.REQUESTED);
		assertThat(progress(ReferralState.PICKED, ReferralState.DECLINED)).as("a declined one does not hide a picked one")
			.isEqualTo(ReferralProgress.PICKED);
		assertThat(progress(ReferralState.DECLINED, ReferralState.DECLINED)).as("only when every one declined")
			.isEqualTo(ReferralProgress.DECLINED);
	}

	private static ReferralProgress progress(ReferralState first, ReferralState... rest) {
		return ReferralCandidateStore.progressOf(EnumSet.of(first, rest));
	}

}
