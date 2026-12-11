package com.jobhunt.contacts.store;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.jobhunt.contacts.Contact;
import com.jobhunt.contacts.ContactOrigin;
import com.jobhunt.contacts.ContactSummary;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The {@code contacts_contact} and {@code contacts_posting_state} tables (and, for retention, the referral
 * candidates). Every write joins the caller's transaction
 * when there is one. Each write that counts as contact activity also sets the posting's {@code last_activity_at},
 * which the 90-day retention job reads.
 */
@Repository
public class ContactStore {

	private static final String COLUMNS = "id, posting_id, origin, source_name, name, role, profile_url, email, phone,"
			+ " created_at, updated_at";

	/** Published first, then extracted, then the user's; each oldest first, emails before phones. */
	private static final String ORDER = " order by case origin when 'PUBLISHED' then 0 when 'EXTRACTED' then 1 else 2 end,"
			+ " created_at, email nulls last, phone nulls last, id";

	private final JdbcClient jdbc;

	ContactStore(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public List<Contact> forPosting(UUID postingId) {
		return jdbc.sql("select " + COLUMNS + " from contacts_contact where posting_id = ?" + ORDER)
			.param(postingId)
			.query(ContactStore::contact)
			.list();
	}

	public Optional<Contact> find(UUID contactId) {
		return jdbc.sql("select " + COLUMNS + " from contacts_contact where id = ?")
			.param(contactId)
			.query(ContactStore::contact)
			.optional();
	}

	/** Stores a new contact and records the activity; {@code sourceName} only for {@link ContactOrigin#PUBLISHED}. */
	public Contact insert(UUID postingId, ContactOrigin origin, String sourceName, ContactFields fields, Instant now) {
		UUID id = UUID.randomUUID();
		Instant at = now.truncatedTo(ChronoUnit.MICROS);
		jdbc.sql("insert into contacts_contact (" + COLUMNS + ") values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")
			.params(id, postingId, origin.name(), sourceName, fields.name(), fields.role(), fields.profileUrl(),
					fields.email(), fields.phone(), timestamp(at), timestamp(at))
			.update();
		touch(postingId, at);
		return new Contact(id, postingId, origin, sourceName, fields.name(), fields.role(), fields.profileUrl(),
				fields.email(), fields.phone(), at, at);
	}

	/** Replaces a contact's fields, keeping its origin, and records the activity; empty when there is none. */
	public Optional<Contact> update(UUID contactId, ContactFields fields, Instant now) {
		Instant at = now.truncatedTo(ChronoUnit.MICROS);
		int updated = jdbc.sql("update contacts_contact set name = ?, role = ?, profile_url = ?, email = ?, phone = ?,"
				+ " updated_at = ? where id = ?")
			.params(fields.name(), fields.role(), fields.profileUrl(), fields.email(), fields.phone(), timestamp(at),
					contactId)
			.update();
		if (updated == 0) {
			return Optional.empty();
		}
		Optional<Contact> contact = find(contactId);
		contact.ifPresent(found -> touch(found.postingId(), at));
		return contact;
	}

	/** Deletes a contact and records the activity; {@code false} when there is none. */
	public boolean delete(UUID contactId, Instant now) {
		Optional<UUID> postingId = jdbc.sql("delete from contacts_contact where id = ? returning posting_id")
			.param(contactId)
			.query(UUID.class)
			.optional();
		postingId.ifPresent(id -> touch(id, now));
		return postingId.isPresent();
	}

	/** Marks that no contact could be found, and records the activity. */
	public void setNotFound(UUID postingId, Instant now) {
		Timestamp at = timestamp(now);
		jdbc.sql("insert into contacts_posting_state (posting_id, not_found_at, last_activity_at) values (?, ?, ?)"
				+ " on conflict (posting_id) do update set not_found_at = excluded.not_found_at,"
				+ " last_activity_at = excluded.last_activity_at")
			.params(postingId, at, at)
			.update();
	}

	/** Undoes "not found"; {@code last_activity_at} is unchanged. */
	public void clearNotFound(UUID postingId) {
		jdbc.sql("update contacts_posting_state set not_found_at = null where posting_id = ?").param(postingId).update();
	}

	public boolean notFound(UUID postingId) {
		return jdbc.sql("select exists (select 1 from contacts_posting_state where posting_id = ?"
				+ " and not_found_at is not null)")
			.param(postingId)
			.query(Boolean.class)
			.single();
	}

	/** When retention last deleted the posting's contact details; {@code null} when never. */
	public java.time.Instant purgedAt(UUID postingId) {
		return jdbc.sql("select purged_at from contacts_posting_state where posting_id = ?")
			.param(postingId)
			.query(java.sql.Timestamp.class)
			.optional()
			.map(java.sql.Timestamp::toInstant)
			.orElse(null);
	}

	/** Whether retention has deleted the posting's contact details (and nothing has happened since). */
	public boolean purged(UUID postingId) {
		return jdbc.sql("select exists (select 1 from contacts_posting_state where posting_id = ?"
				+ " and purged_at is not null and purged_at >= last_activity_at)")
			.param(postingId)
			.query(Boolean.class)
			.single();
	}

	/**
	 * Remembers values the user removed from a published or extracted contact, so the contacts step does not record
	 * them again.
	 * @param keys {@link com.jobhunt.contacts.extract.FoundContact#key} values
	 */
	public void suppress(UUID postingId, Collection<String> keys, Instant now) {
		for (String key : keys) {
			jdbc.sql("insert into contacts_suppressed_value (posting_id, value_key, created_at) values (?, ?, ?)"
					+ " on conflict do nothing")
				.params(postingId, key, timestamp(now))
				.update();
		}
	}

	/** The keys of the values the user removed from the posting's published or extracted contacts. */
	public Set<String> suppressedKeys(UUID postingId) {
		return new HashSet<>(jdbc.sql("select value_key from contacts_suppressed_value where posting_id = ?")
			.param(postingId)
			.query(String.class)
			.list());
	}

	/** The count and mark of each posting that has contacts or a state row. */
	public Map<UUID, ContactSummary> summaries(Collection<UUID> postingIds) {
		Map<UUID, ContactSummary> summaries = new HashMap<>();
		if (postingIds.isEmpty()) {
			return summaries;
		}
		UUID[] ids = postingIds.stream().distinct().toArray(UUID[]::new);
		jdbc.sql("""
				select p.id, (select count(*) from contacts_contact c where c.posting_id = p.id) as contacts,
				    s.not_found_at is not null as not_found
				from unnest(?::uuid[]) as p(id)
				left join contacts_posting_state s on s.posting_id = p.id""")
			.param(ids)
			.query((rows, n) -> {
				int count = rows.getInt("contacts");
				boolean notFound = rows.getBoolean("not_found");
				if (count > 0 || notFound) {
					summaries.put(rows.getObject("id", UUID.class), new ContactSummary(count, notFound));
				}
				return null;
			})
			.list();
		return summaries;
	}

	/**
	 * Postings whose last contact activity was before {@code cutoff} and that retention has not purged since, oldest
	 * first.
	 */
	public List<UUID> duePurge(Instant cutoff) {
		return jdbc.sql("select posting_id from contacts_posting_state where last_activity_at < ?"
				+ " and (purged_at is null or purged_at < last_activity_at) order by last_activity_at, posting_id")
			.param(timestamp(cutoff))
			.query(UUID.class)
			.list();
	}

	/**
	 * Locks the posting's state row until the transaction ends, and says whether a purge is still due: its last
	 * activity is before {@code cutoff} and it has not been purged since.
	 */
	public boolean lockIfDuePurge(UUID postingId, Instant cutoff) {
		return jdbc.sql("select last_activity_at < ? and (purged_at is null or purged_at < last_activity_at)"
				+ " from contacts_posting_state where posting_id = ? for update")
			.params(timestamp(cutoff), postingId)
			.query(Boolean.class)
			.optional()
			.orElse(false);
	}

	/**
	 * Locks the posting's state row, when it has one, until the transaction ends, and says whether its last contact
	 * activity is at or after {@code since}: such a posting is kept whole. {@code false} when it has no state row.
	 */
	public boolean lockActiveSince(UUID postingId, Instant since) {
		return jdbc.sql("select last_activity_at >= ? from contacts_posting_state where posting_id = ? for update")
			.params(timestamp(since), postingId)
			.query(Boolean.class)
			.optional()
			.orElse(false);
	}

	/**
	 * Deletes every contact and referral candidate of a posting and its suppressed values, and marks it purged now
	 * (and its candidates removed, when it had any). Its state row ("not found" and the last activity) is kept.
	 * @return the contacts and candidates deleted
	 */
	public int purge(UUID postingId, Instant now) {
		int deleted = jdbc.sql("delete from contacts_contact where posting_id = ?").param(postingId).update();
		int candidates = jdbc.sql("delete from contacts_referral_candidate where posting_id = ?")
			.param(postingId)
			.update();
		jdbc.sql("delete from contacts_suppressed_value where posting_id = ?").param(postingId).update();
		jdbc.sql("update contacts_posting_state set purged_at = ?,"
				+ " candidates_purged_at = case when ? then ? else candidates_purged_at end where posting_id = ?")
			.params(timestamp(now), candidates > 0, timestamp(now), postingId)
			.update();
		return deleted + candidates;
	}

	/**
	 * Whether retention has deleted the posting's referral candidates (and no contact activity has happened since).
	 */
	public boolean candidatesPurged(UUID postingId) {
		return jdbc.sql("select exists (select 1 from contacts_posting_state where posting_id = ?"
				+ " and candidates_purged_at is not null and candidates_purged_at >= last_activity_at)")
			.param(postingId)
			.query(Boolean.class)
			.single();
	}

	/**
	 * Records contact activity on a posting now, creating its state row if it has none: the 90-day retention clock
	 * starts again.
	 */
	public void touch(UUID postingId, Instant now) {
		jdbc.sql("insert into contacts_posting_state (posting_id, last_activity_at) values (?, ?)"
				+ " on conflict (posting_id) do update set last_activity_at = excluded.last_activity_at")
			.params(postingId, timestamp(now))
			.update();
	}

	private static Contact contact(ResultSet rows, int rowNumber) throws SQLException {
		return new Contact(rows.getObject("id", UUID.class), rows.getObject("posting_id", UUID.class),
				ContactOrigin.valueOf(rows.getString("origin")), rows.getString("source_name"), rows.getString("name"),
				rows.getString("role"), rows.getString("profile_url"), rows.getString("email"), rows.getString("phone"),
				rows.getTimestamp("created_at").toInstant(), rows.getTimestamp("updated_at").toInstant());
	}

	private static Timestamp timestamp(Instant instant) {
		return Timestamp.from(instant.truncatedTo(ChronoUnit.MICROS));
	}

}
