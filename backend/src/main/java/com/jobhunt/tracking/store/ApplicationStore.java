package com.jobhunt.tracking.store;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.jobhunt.sourcing.WorkMode;
import com.jobhunt.tracking.ApplicationChannel;
import com.jobhunt.tracking.ApplicationStatus;
import com.jobhunt.tracking.StatusActor;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The {@code tracking_application} and {@code tracking_status_history} tables, the only code that writes them (AD-5).
 * Every write joins the caller's transaction when there is one. History rows are only inserted: the database refuses
 * to update or delete them. Every read but {@link #dueContactRemoval} skips removed applications. Only the 21-day
 * No-response job ({@link #dueNoResponse}, {@link #lockIfDueForNoResponse}) writes {@code SYSTEM} history rows.
 */
@Repository
public class ApplicationStore {

	private static final String COLUMNS = "id, posting_id, company, title, job_url, work_mode, location, applied_at,"
			+ " channel, resume_hash, contact_name, contact_role, contact_email, contact_phone, contact_not_found,"
			+ " contact_removed_at, status, created_at, updated_at, removed_at, draft_id, reply_received_at, replied_by";

	/** An application's contact fields, any of them set. */
	private static final String HAS_CONTACT = "num_nonnulls(contact_name, contact_role, contact_email, contact_phone) > 0";

	/** An application's personal data (DPDP): a contact field or who replied, any of them set. */
	private static final String HAS_PERSONAL_DATA = "num_nonnulls(contact_name, contact_role, contact_email,"
			+ " contact_phone, replied_by) > 0";

	/** Clears the contact fields and the reply (a reply's date and who sent it are set or cleared together). */
	private static final String CLEAR_PERSONAL_DATA = "contact_name = null, contact_role = null, contact_email = null,"
			+ " contact_phone = null, reply_received_at = null, replied_by = null";

	/**
	 * The latest of an application's latest {@code USER} history row, its last contact change and the last time the
	 * user recorded or cleared a reply: retention counts from it. A {@code SYSTEM} row (the 21-day No response) is not
	 * activity, so it never extends how long personal data is kept.
	 */
	private static final String LAST_CHANGE = "greatest((select max(h.changed_at) from tracking_status_history h"
			+ " where h.application_id = tracking_application.id and h.actor = 'USER'), contact_updated_at,"
			+ " reply_updated_at)";

	/**
	 * Whether an application is due to move to No response: shown, and its latest history row is one of
	 * {@link #AWAITING_SQL} and at or before the cutoff (the one parameter). Reads the application as {@code a}.
	 */
	private static final String DUE_NO_RESPONSE = "a.removed_at is null and a.status in %1$s and exists (select 1"
			+ " from (select h.status, h.changed_at from tracking_status_history h where h.application_id = a.id"
			+ " order by h.changed_at desc, h.seq desc limit 1) latest where latest.status in %1$s"
			+ " and latest.changed_at <= ?)";

	/** The tracker list shows at most this many applications, the newest applied. */
	public static final int MAX_LISTED = 500;

	/** The statuses that free a posting's open slot, as the V10 partial unique index names them. */
	static final String TERMINAL_SQL = "('REJECTED', 'WITHDRAWN', 'NO_RESPONSE')";

	/** The statuses that wait for a reply ({@link ApplicationStatus#awaitingReply()}), as SQL. */
	static final String AWAITING_SQL = "('APPLIED', 'REFERRAL_REQUESTED', 'REFERRED')";

	private final JdbcClient jdbc;

	ApplicationStore(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Stores a new application with its first history row ({@code status}, {@code actor}, {@code now}).
	 * @param resumeHash the resume version sent, which must exist in {@code resumes}; {@code null} for none
	 * @throws org.springframework.dao.DuplicateKeyException when {@code postingId} already has an open application
	 * and {@code status} is not terminal
	 */
	public UUID insert(UUID postingId, ApplicationFields fields, String resumeHash, ApplicationStatus status,
			StatusActor actor, Instant now) {
		return insert(postingId, null, fields, resumeHash, status, actor, now);
	}

	/**
	 * As {@link #insert(UUID, ApplicationFields, String, ApplicationStatus, StatusActor, Instant)}, sent from a draft
	 * (Open in Gmail).
	 * @param draftId the draft it was sent from; {@code null} for none
	 * @throws org.springframework.dao.DuplicateKeyException also when {@code draftId} already has an open application
	 */
	public UUID insert(UUID postingId, UUID draftId, ApplicationFields fields, String resumeHash,
			ApplicationStatus status, StatusActor actor, Instant now) {
		UUID id = UUID.randomUUID();
		Timestamp at = timestamp(now);
		jdbc.sql("insert into tracking_application (id, posting_id, draft_id, company, title, job_url, work_mode,"
				+ " location, applied_at, channel, resume_hash, contact_name, contact_role, contact_email,"
				+ " contact_phone, contact_not_found, contact_updated_at, status, created_at, updated_at)"
				+ " values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")
			.params(id, postingId, draftId, fields.company(), fields.title(), fields.jobUrl(),
					fields.workMode().name(), fields.location(), fields.appliedAt(), fields.channel().name(),
					resumeHash, fields.contactName(), fields.contactRole(), fields.contactEmail(),
					fields.contactPhone(), fields.contactNotFound(), at, status.name(), at, at)
			.update();
		appendHistory(id, status, actor, null, at);
		return id;
	}

	/**
	 * As {@link #insert(UUID, UUID, ApplicationFields, String, ApplicationStatus, StatusActor, Instant)}, inside a
	 * savepoint of the caller's transaction (which it requires): when the insert is refused as a duplicate, only it is
	 * rolled back, so the caller can still read, for instance the racing click's application.
	 * @throws org.springframework.dao.DuplicateKeyException as {@code insert}, with the transaction still usable
	 */
	public UUID insertInSavepoint(UUID postingId, UUID draftId, ApplicationFields fields, String resumeHash,
			ApplicationStatus status, StatusActor actor, Instant now) {
		jdbc.sql("savepoint tracking_application_insert").update();
		try {
			UUID id = insert(postingId, draftId, fields, resumeHash, status, actor, now);
			jdbc.sql("release savepoint tracking_application_insert").update();
			return id;
		}
		catch (DuplicateKeyException ex) {
			jdbc.sql("rollback to savepoint tracking_application_insert").update();
			throw ex;
		}
	}

	/** The draft's open shown application (not terminal, not removed); empty when it has none. */
	public Optional<ApplicationRow> openForDraft(UUID draftId) {
		return jdbc.sql("select " + COLUMNS + " from tracking_application where draft_id = ? and removed_at is null"
				+ " and status not in " + TERMINAL_SQL)
			.param(draftId)
			.query(ApplicationStore::row)
			.optional();
	}

	/** A shown application; empty when there is none with that id or it was removed. */
	public Optional<ApplicationRow> find(UUID id) {
		return jdbc.sql("select " + COLUMNS + " from tracking_application where id = ? and removed_at is null")
			.param(id)
			.query(ApplicationStore::row)
			.optional();
	}

	/** As {@link #find}, and locks the row until the transaction ends. */
	public Optional<ApplicationRow> lock(UUID id) {
		return jdbc.sql("select " + COLUMNS + " from tracking_application where id = ? and removed_at is null for update")
			.param(id)
			.query(ApplicationStore::row)
			.optional();
	}

	/**
	 * Replaces an application's fields other than its status and link, and its resume. When the contact name, role,
	 * email or phone change, {@code contact_updated_at} becomes {@code now} (SET reads the old values).
	 * @param resumeHash the resume version sent, which must exist in {@code resumes}; {@code null} for none
	 */
	public void updateFields(UUID id, ApplicationFields fields, String resumeHash, Instant now) {
		Timestamp at = timestamp(now);
		jdbc.sql("update tracking_application set company = ?, title = ?, job_url = ?, work_mode = ?, location = ?,"
				+ " applied_at = ?, channel = ?, resume_hash = ?, contact_updated_at = case when (contact_name,"
				+ " contact_role, contact_email, contact_phone) is distinct from (?::text, ?::text, ?::text, ?::text)"
				+ " then ? else contact_updated_at end, contact_name = ?, contact_role = ?, contact_email = ?,"
				+ " contact_phone = ?, contact_not_found = ?, updated_at = ? where id = ? and removed_at is null")
			.params(fields.company(), fields.title(), fields.jobUrl(), fields.workMode().name(), fields.location(),
					fields.appliedAt(), fields.channel().name(), resumeHash, fields.contactName(), fields.contactRole(),
					fields.contactEmail(), fields.contactPhone(), at, fields.contactName(), fields.contactRole(),
					fields.contactEmail(), fields.contactPhone(), fields.contactNotFound(), at, id)
			.update();
	}

	/**
	 * Sets an application's status and appends the history row.
	 * @throws org.springframework.dao.DuplicateKeyException when the change would give its posting a second open
	 * application
	 */
	public void changeStatus(UUID id, ApplicationStatus status, StatusActor actor, Instant now) {
		changeStatus(id, status, actor, null, now);
	}

	/** As {@link #changeStatus(UUID, ApplicationStatus, StatusActor, Instant)}, with a note on the history row. */
	public void changeStatus(UUID id, ApplicationStatus status, StatusActor actor, String note, Instant now) {
		Timestamp at = timestamp(now);
		jdbc.sql("update tracking_application set status = ?, updated_at = ? where id = ? and removed_at is null")
			.params(status.name(), at, id)
			.update();
		appendHistory(id, status, actor, note, at);
	}

	/**
	 * Records a reply on a shown application, replacing any recorded before. Not a status change: no history row, but
	 * the user's activity, so {@code reply_updated_at} becomes {@code now} (retention counts from it).
	 * @param receivedAt the IST date the reply came
	 * @param repliedBy who replied, trimmed, 1 to 200 characters
	 */
	public void setReply(UUID id, LocalDate receivedAt, String repliedBy, Instant now) {
		Timestamp at = timestamp(now);
		jdbc.sql("update tracking_application set reply_received_at = ?, replied_by = ?, reply_updated_at = ?,"
				+ " updated_at = ? where id = ? and removed_at is null")
			.params(receivedAt, repliedBy, at, at, id)
			.update();
	}

	/**
	 * Clears a shown application's reply date and who replied, setting {@code reply_updated_at} to {@code now}; its
	 * status and history are left as they are. Nothing changes when it has no reply.
	 */
	public void clearReply(UUID id, Instant now) {
		Timestamp at = timestamp(now);
		jdbc.sql("update tracking_application set reply_received_at = null, replied_by = null, reply_updated_at = ?,"
				+ " updated_at = ? where id = ? and removed_at is null and reply_received_at is not null")
			.params(at, at, id)
			.update();
	}

	/**
	 * Removes a shown application (a soft delete) and clears its contact name, role, email and phone and its reply
	 * (DPDP), recording {@code contact_removed_at} when it had a contact field; {@code false} when there is none or it
	 * was already removed.
	 */
	public boolean remove(UUID id, Instant now) {
		Timestamp at = timestamp(now);
		return jdbc.sql("update tracking_application set removed_at = ?, updated_at = ?,"
				+ " contact_removed_at = case when " + HAS_CONTACT + " then ? else contact_removed_at end, "
				+ CLEAR_PERSONAL_DATA + " where id = ? and removed_at is null")
			.params(at, at, at, id)
			.update() == 1;
	}

	/** An application's history, newest first. */
	public List<StatusChange> history(UUID id) {
		return jdbc.sql("select status, actor, note, changed_at from tracking_status_history where application_id = ?"
				+ " order by changed_at desc, seq desc")
			.param(id)
			.query((rows, n) -> new StatusChange(ApplicationStatus.valueOf(rows.getString("status")),
					StatusActor.valueOf(rows.getString("actor")), rows.getString("note"),
					rows.getTimestamp("changed_at").toInstant()))
			.list();
	}

	/** The shown applications matching {@code filter}, newest applied first, at most {@value #MAX_LISTED}. */
	public List<ApplicationRow> search(ApplicationFilter filter) {
		ApplicationSearch.Query query = ApplicationSearch.where(filter);
		return jdbc.sql("select " + COLUMNS + " from tracking_application" + query.sql()
				+ ApplicationSearch.order(filter) + " limit " + MAX_LISTED)
			.params(query.params())
			.query(ApplicationStore::row)
			.list();
	}

	/**
	 * The companies of every shown application, each once whatever its case (as first added), sorted
	 * case-insensitively.
	 */
	public List<String> companies() {
		return jdbc.sql("select (array_agg(company order by created_at, id))[1] from tracking_application"
				+ " where removed_at is null group by lower(company) order by lower(company)")
			.query(String.class)
			.list();
	}

	/** Whether the posting has an open application: shown and not in a terminal status. */
	public boolean hasOpen(UUID postingId) {
		return jdbc.sql("select exists (select 1 from tracking_application where posting_id = ? and removed_at is null"
				+ " and status not in " + TERMINAL_SQL + ")")
			.param(postingId)
			.query(Boolean.class)
			.single();
	}

	/** The posting's open shown application, else its latest shown one; empty when none. */
	public Optional<ApplicationRow> forPosting(UUID postingId) {
		return jdbc.sql("select " + COLUMNS + " from tracking_application where posting_id = ? and removed_at is null"
				+ " order by case when status in " + TERMINAL_SQL + " then 1 else 0 end,"
				+ " applied_at desc, created_at desc, id limit 1")
			.param(postingId)
			.query(ApplicationStore::row)
			.optional();
	}

	/**
	 * Applications, removed ones included, that still have personal data (a contact field or who replied) and whose
	 * latest USER history row, last contact change and last reply change are all before {@code cutoff}, oldest first.
	 */
	public List<UUID> dueContactRemoval(Instant cutoff) {
		return jdbc.sql("select id from tracking_application where " + HAS_PERSONAL_DATA + " and " + LAST_CHANGE
				+ " < ? order by created_at, id")
			.param(timestamp(cutoff))
			.query(UUID.class)
			.list();
	}

	/**
	 * Clears an application's contact name, role, email and phone and its reply (date and who replied), recording
	 * {@code contact_removed_at} when it had a contact field, after locking its row and checking again that it is due:
	 * a status change, contact edit or reply committed meanwhile keeps it whole. Must run in a transaction.
	 * @return {@code true} if they were cleared now
	 */
	public boolean clearContactIfDue(UUID id, Instant cutoff, Instant now) {
		boolean exists = jdbc.sql("select 1 from tracking_application where id = ? for update")
			.param(id)
			.query(Integer.class)
			.optional()
			.isPresent();
		if (!exists) {
			return false;
		}
		Timestamp at = timestamp(now);
		// A new statement after the lock: it sees every history row committed before the lock was granted.
		return jdbc.sql("update tracking_application set contact_removed_at = case when " + HAS_CONTACT
				+ " then ? else contact_removed_at end, " + CLEAR_PERSONAL_DATA + ", updated_at = ?"
				+ " where id = ? and " + HAS_PERSONAL_DATA + " and " + LAST_CHANGE + " < ?")
			.params(at, at, id, timestamp(cutoff))
			.update() == 1;
	}

	/**
	 * Shown applications whose latest history row is Applied, Referral requested or Referred and at or before
	 * {@code cutoff}: due to move to No response. Oldest first.
	 */
	public List<UUID> dueNoResponse(Instant cutoff) {
		return jdbc.sql("select a.id from tracking_application a where " + DUE_NO_RESPONSE.formatted(AWAITING_SQL)
				+ " order by a.created_at, a.id")
			.param(timestamp(cutoff))
			.query(UUID.class)
			.list();
	}

	/**
	 * Locks a shown application's row, skipping it when another transaction holds it ({@code FOR UPDATE SKIP LOCKED}),
	 * then checks again that it is due to move to No response. Must run in a transaction.
	 * @return the locked row when it is still due; empty when it is locked elsewhere, removed, or no longer due
	 */
	public Optional<ApplicationRow> lockIfDueForNoResponse(UUID id, Instant cutoff) {
		Optional<ApplicationRow> locked = jdbc
			.sql("select " + COLUMNS + " from tracking_application where id = ? and removed_at is null"
					+ " for update skip locked")
			.param(id)
			.query(ApplicationStore::row)
			.optional();
		if (locked.isEmpty()) {
			return locked;
		}
		// A new statement after the lock: it sees every history row committed before the lock was granted.
		boolean due = jdbc.sql("select exists (select 1 from tracking_application a where a.id = ? and "
				+ DUE_NO_RESPONSE.formatted(AWAITING_SQL) + ")")
			.params(id, timestamp(cutoff))
			.query(Boolean.class)
			.single();
		return due ? locked : Optional.empty();
	}

	private void appendHistory(UUID applicationId, ApplicationStatus status, StatusActor actor, String note,
			Timestamp at) {
		jdbc.sql("insert into tracking_status_history (id, application_id, status, actor, note, changed_at)"
				+ " values (?, ?, ?, ?, ?, ?)")
			.params(UUID.randomUUID(), applicationId, status.name(), actor.name(), note, at)
			.update();
	}

	private static ApplicationRow row(ResultSet rows, int rowNumber) throws SQLException {
		ApplicationFields fields = new ApplicationFields(rows.getString("company"), rows.getString("title"),
				rows.getString("job_url"), WorkMode.valueOf(rows.getString("work_mode")), rows.getString("location"),
				rows.getObject("applied_at", LocalDate.class), ApplicationChannel.valueOf(rows.getString("channel")),
				rows.getString("contact_name"), rows.getString("contact_role"), rows.getString("contact_email"),
				rows.getString("contact_phone"), rows.getBoolean("contact_not_found"));
		return new ApplicationRow(rows.getObject("id", UUID.class), rows.getObject("posting_id", UUID.class), fields,
				rows.getString("resume_hash"), ApplicationStatus.valueOf(rows.getString("status")),
				instant(rows, "contact_removed_at"), instant(rows, "created_at"), instant(rows, "updated_at"),
				instant(rows, "removed_at"), rows.getObject("draft_id", UUID.class),
				rows.getObject("reply_received_at", LocalDate.class), rows.getString("replied_by"));
	}

	private static Instant instant(ResultSet rows, String column) throws SQLException {
		Timestamp value = rows.getTimestamp(column);
		return value == null ? null : value.toInstant();
	}

	private static Timestamp timestamp(Instant instant) {
		return Timestamp.from(instant.truncatedTo(ChronoUnit.MICROS));
	}

}
