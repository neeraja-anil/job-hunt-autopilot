package com.jobhunt.inbox.postings;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The posting's Referrals section (CAP-6): the LinkedIn People searches for someone who could refer the user, and the
 * people they picked, each with a connection note and a follow-up message to copy. Nothing is sent and LinkedIn is
 * never requested: the user opens the searches and pastes the texts.
 * @param searchLinks "People you know there" and "Engineers there", for a qualifying or applied posting; empty
 * otherwise
 * @param candidates oldest added first
 * @param editable candidates can be added and changed: the posting is qualifying or applied
 * @param candidatesRemoved retention deleted the posting's referral candidates 90 days after its last contact
 * activity, and it has none now
 */
public record InboxReferrals(
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "LinkedIn People searches to open by hand, for a qualifying or applied posting; empty otherwise") List<InboxPeopleSearchLink> searchLinks,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<InboxReferralCandidate> candidates,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "Candidates can be added and changed: the posting is qualifying or applied") boolean editable,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "Referral candidates were removed 90 days after the last contact activity, and there are none now") boolean candidatesRemoved) {
}
