package com.jobhunt.drafting.referral;

import java.util.Map;

import com.jobhunt.drafting.ReferralDraft;
import com.jobhunt.drafting.template.Placeholders;
import com.jobhunt.drafting.template.ReferralNotes;

/**
 * A stored referral draft as it is read: its {@code {first_name}} filled from the candidate's current name, the
 * first word of it ({@link ReferralNotes#greeting}), or "there" in the note when the name does not fit in 199
 * characters. The stored texts hold no name, so a renamed candidate is greeted by the new name. The user's edits are
 * their own text and are left as written.
 */
final class ReferralReading {

	private ReferralReading() {
	}

	static ReferralDraft render(ReferralDraft stored, String candidateName) {
		String note = stored.generatedNote() == null ? null : ReferralNotes.greet(stored.generatedNote(), candidateName);
		String message = Placeholders.fill(stored.generatedMessage(),
				Map.of(Placeholders.FIRST_NAME, ReferralNotes.greeting(candidateName)));
		return new ReferralDraft(stored.id(), stored.candidateId(), stored.postingId(), stored.engine(),
				stored.factId(), stored.profileVersion(), note, stored.noteProblem(), message, stored.editedNote(),
				stored.editedMessage(), stored.createdAt(), stored.editedAt());
	}

}
