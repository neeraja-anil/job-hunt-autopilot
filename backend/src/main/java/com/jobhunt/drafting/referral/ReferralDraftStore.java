package com.jobhunt.drafting.referral;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.jobhunt.drafting.DraftEngine;
import com.jobhunt.drafting.ReferralDraft;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The {@code drafting_referral_draft} table, the only code that writes it (AD-5). Every write joins the caller's
 * transaction when there is one. The generated texts are written once; the database refuses to change them, so a
 * regenerated draft is a new row. Rows are returned as stored: {@code {first_name}} unfilled.
 */
@Repository
public class ReferralDraftStore {

	private static final String COLUMNS = "id, candidate_id, posting_id, engine, fact_id, profile_version,"
			+ " generated_note, note_problem, generated_message, edited_note, edited_message, created_at, edited_at";

	private final JdbcClient jdbc;

	ReferralDraftStore(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Stores a candidate's draft, replacing any earlier one (and its edits).
	 * @param note {@code null} when it cannot fit, with {@code noteProblem} saying so
	 */
	public UUID replace(UUID candidateId, UUID postingId, DraftEngine engine, String factId, String profileVersion,
			String note, String noteProblem, String message, Instant now) {
		jdbc.sql("delete from drafting_referral_draft where candidate_id = ?").param(candidateId).update();
		UUID id = UUID.randomUUID();
		jdbc.sql("insert into drafting_referral_draft (id, candidate_id, posting_id, engine, fact_id, profile_version,"
				+ " generated_note, note_problem, generated_message, created_at) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")
			.params(id, candidateId, postingId, engine.name(), factId, profileVersion, note, noteProblem, message,
					timestamp(now))
			.update();
		return id;
	}

	public Optional<ReferralDraft> forCandidate(UUID candidateId) {
		return jdbc.sql("select " + COLUMNS + " from drafting_referral_draft where candidate_id = ?")
			.param(candidateId)
			.query(ReferralDraftStore::row)
			.optional();
	}

	public List<ReferralDraft> forCandidates(Collection<UUID> candidateIds) {
		if (candidateIds.isEmpty()) {
			return List.of();
		}
		return jdbc.sql("select " + COLUMNS + " from drafting_referral_draft where candidate_id = any(?::uuid[])")
			.param(candidateIds.stream().distinct().toArray(UUID[]::new))
			.query(ReferralDraftStore::row)
			.list();
	}

	/** Sets the user's edits ({@code null} for the generated text); {@code false} when there is no such draft. */
	public boolean updateEdits(UUID candidateId, String editedNote, String editedMessage, Instant now) {
		return jdbc.sql("update drafting_referral_draft set edited_note = ?, edited_message = ?, edited_at = ?"
				+ " where candidate_id = ?")
			.params(editedNote, editedMessage, timestamp(now), candidateId)
			.update() == 1;
	}

	/** Drafts with an edit, oldest edit first: the retention job's candidates. */
	public List<ReferralDraft> edited() {
		return jdbc.sql("select " + COLUMNS + " from drafting_referral_draft where edited_note is not null"
				+ " or edited_message is not null order by edited_at, id")
			.query(ReferralDraftStore::row)
			.list();
	}

	/** Clears a draft's edits; {@code false} when it had none. */
	public boolean clearEdits(UUID id) {
		return jdbc.sql("update drafting_referral_draft set edited_note = null, edited_message = null where id = ?"
				+ " and (edited_note is not null or edited_message is not null)")
			.param(id)
			.update() == 1;
	}

	private static ReferralDraft row(ResultSet rows, int rowNumber) throws SQLException {
		Timestamp edited = rows.getTimestamp("edited_at");
		return new ReferralDraft(rows.getObject("id", UUID.class), rows.getObject("candidate_id", UUID.class),
				rows.getObject("posting_id", UUID.class), DraftEngine.valueOf(rows.getString("engine")),
				rows.getString("fact_id"), rows.getString("profile_version"), rows.getString("generated_note"),
				rows.getString("note_problem"), rows.getString("generated_message"), rows.getString("edited_note"),
				rows.getString("edited_message"), rows.getTimestamp("created_at").toInstant(),
				edited == null ? null : edited.toInstant());
	}

	private static Timestamp timestamp(Instant instant) {
		return Timestamp.from(instant.truncatedTo(ChronoUnit.MICROS));
	}

}
