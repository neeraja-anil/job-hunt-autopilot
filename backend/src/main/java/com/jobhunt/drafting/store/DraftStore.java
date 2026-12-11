package com.jobhunt.drafting.store;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.jobhunt.drafting.DraftEngine;
import com.jobhunt.drafting.PostingDraft;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The {@code drafting_draft} table, the only code that writes it (AD-5). Every write joins the caller's transaction
 * when there is one. The generated subject and body are written once; the database refuses to change them.
 */
@Repository
public class DraftStore {

	private static final String COLUMNS = "id, posting_id, engine, fact_ids, profile_version, generated_subject,"
			+ " generated_body, edited_subject, edited_body, created_at, edited_at, sent";

	private final JdbcClient jdbc;

	DraftStore(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** Stores a posting's draft; the posting must have none yet. */
	public UUID insert(UUID postingId, DraftEngine engine, List<String> factIds, String profileVersion, String subject,
			String body, Instant now) {
		UUID id = UUID.randomUUID();
		jdbc.sql("insert into drafting_draft (id, posting_id, engine, fact_ids, profile_version, generated_subject,"
				+ " generated_body, created_at) values (?, ?, ?, ?, ?, ?, ?, ?)")
			.params(id, postingId, engine.name(), factIds.toArray(String[]::new), profileVersion, subject, body,
					timestamp(now))
			.update();
		return id;
	}

	public Optional<PostingDraft> find(UUID id) {
		return jdbc.sql("select " + COLUMNS + " from drafting_draft where id = ?")
			.param(id)
			.query(DraftStore::row)
			.optional();
	}

	public Optional<PostingDraft> forPosting(UUID postingId) {
		return jdbc.sql("select " + COLUMNS + " from drafting_draft where posting_id = ?")
			.param(postingId)
			.query(DraftStore::row)
			.optional();
	}

	/**
	 * Sets the user's edits ({@code null} for the generated text); {@code false} when there is no such draft.
	 */
	public boolean updateEdits(UUID id, String editedSubject, String editedBody, Instant now) {
		return jdbc.sql("update drafting_draft set edited_subject = ?, edited_body = ?, edited_at = ? where id = ?")
			.params(editedSubject, editedBody, timestamp(now), id)
			.update() == 1;
	}

	/** Marks whether the draft has an open application sent from it; {@code false} when there is no such draft. */
	public boolean setSent(UUID id, boolean sent) {
		return jdbc.sql("update drafting_draft set sent = ? where id = ?").params(sent, id).update() == 1;
	}

	/** Drafts with an edit, oldest edit first: the retention job's candidates. */
	public List<PostingDraft> edited() {
		return jdbc.sql("select " + COLUMNS + " from drafting_draft where edited_subject is not null"
				+ " or edited_body is not null order by edited_at, id")
			.query(DraftStore::row)
			.list();
	}

	/**
	 * Clears a draft's edits when they were last saved at or before {@code cutoff}; {@code false} when nothing was
	 * cleared (an edit saved since is kept).
	 */
	public boolean clearEditsSavedBy(UUID id, Instant cutoff) {
		return jdbc.sql("update drafting_draft set edited_subject = null, edited_body = null where id = ?"
				+ " and (edited_subject is not null or edited_body is not null) and (edited_at is null or edited_at <= ?)")
			.params(id, timestamp(cutoff))
			.update() == 1;
	}

	private static PostingDraft row(ResultSet rows, int rowNumber) throws SQLException {
		Array facts = rows.getArray("fact_ids");
		List<String> factIds = facts == null ? List.of() : Arrays.asList((String[]) facts.getArray());
		Timestamp edited = rows.getTimestamp("edited_at");
		return new PostingDraft(rows.getObject("id", UUID.class), rows.getObject("posting_id", UUID.class),
				DraftEngine.valueOf(rows.getString("engine")), factIds, rows.getString("profile_version"),
				rows.getString("generated_subject"), rows.getString("generated_body"), rows.getString("edited_subject"),
				rows.getString("edited_body"), rows.getTimestamp("created_at").toInstant(),
				edited == null ? null : edited.toInstant(), rows.getBoolean("sent"));
	}

	private static Timestamp timestamp(Instant instant) {
		return Timestamp.from(instant.truncatedTo(ChronoUnit.MICROS));
	}

}
