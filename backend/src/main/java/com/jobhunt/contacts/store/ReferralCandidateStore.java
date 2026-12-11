package com.jobhunt.contacts.store;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.jobhunt.contacts.ReferralCandidate;
import com.jobhunt.contacts.ReferralProgress;
import com.jobhunt.contacts.ReferralState;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The {@code contacts_referral_candidate} table, the only code that writes it (AD-5, AD-20). Every write joins the
 * caller's transaction when there is one, and records contact activity on the posting ({@link ContactStore#touch}),
 * which the 90-day retention job reads.
 */
@Repository
public class ReferralCandidateStore {

	private static final String COLUMNS = "id, posting_id, name, role, profile_url, notes, state, state_changed_at,"
			+ " created_at, updated_at";

	private final JdbcClient jdbc;

	private final ContactStore contacts;

	ReferralCandidateStore(JdbcClient jdbc, ContactStore contacts) {
		this.jdbc = jdbc;
		this.contacts = contacts;
	}

	/** A posting's candidates, oldest added first. */
	public List<ReferralCandidate> forPosting(UUID postingId) {
		return jdbc.sql("select " + COLUMNS + " from contacts_referral_candidate where posting_id = ?"
				+ " order by created_at, id")
			.param(postingId)
			.query(ReferralCandidateStore::candidate)
			.list();
	}

	public Optional<ReferralCandidate> find(UUID candidateId) {
		return jdbc.sql("select " + COLUMNS + " from contacts_referral_candidate where id = ?")
			.param(candidateId)
			.query(ReferralCandidateStore::candidate)
			.optional();
	}

	/** Those of {@code candidateIds} that exist. */
	public Set<UUID> existing(Collection<UUID> candidateIds) {
		if (candidateIds.isEmpty()) {
			return Set.of();
		}
		return new HashSet<>(jdbc.sql("select id from contacts_referral_candidate where id = any(?::uuid[])")
			.param(candidateIds.stream().distinct().toArray(UUID[]::new))
			.query(UUID.class)
			.list());
	}

	/** Stores a new {@link ReferralState#PICKED} candidate and records the activity. */
	public ReferralCandidate insert(UUID postingId, CandidateFields fields, Instant now) {
		UUID id = UUID.randomUUID();
		Instant at = now.truncatedTo(ChronoUnit.MICROS);
		jdbc.sql("insert into contacts_referral_candidate (" + COLUMNS + ") values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")
			.params(id, postingId, fields.name(), fields.role(), fields.profileUrl(), fields.notes(),
					ReferralState.PICKED.name(), timestamp(at), timestamp(at), timestamp(at))
			.update();
		contacts.touch(postingId, at);
		return new ReferralCandidate(id, postingId, fields.name(), fields.role(), fields.profileUrl(), fields.notes(),
				ReferralState.PICKED, at, at, at);
	}

	/** Replaces a candidate's fields, keeping its state, and records the activity; empty when there is none. */
	public Optional<ReferralCandidate> update(UUID candidateId, CandidateFields fields, Instant now) {
		Instant at = now.truncatedTo(ChronoUnit.MICROS);
		int updated = jdbc.sql("update contacts_referral_candidate set name = ?, role = ?, profile_url = ?, notes = ?,"
				+ " updated_at = ? where id = ?")
			.params(fields.name(), fields.role(), fields.profileUrl(), fields.notes(), timestamp(at), candidateId)
			.update();
		return touched(updated, candidateId, at);
	}

	/**
	 * Sets a candidate's state and when it was set, and records the activity; empty when there is none. Setting the
	 * state it already has changes nothing.
	 */
	public Optional<ReferralCandidate> setState(UUID candidateId, ReferralState state, Instant now) {
		Instant at = now.truncatedTo(ChronoUnit.MICROS);
		int updated = jdbc.sql("update contacts_referral_candidate set state = ?, state_changed_at = ?, updated_at = ?"
				+ " where id = ? and state <> ?")
			.params(state.name(), timestamp(at), timestamp(at), candidateId, state.name())
			.update();
		if (updated == 0) {
			return find(candidateId);
		}
		return touched(updated, candidateId, at);
	}

	/** Deletes a candidate and records the activity; {@code false} when there is none. */
	public boolean delete(UUID candidateId, Instant now) {
		Optional<UUID> postingId = jdbc.sql("delete from contacts_referral_candidate where id = ? returning posting_id")
			.param(candidateId)
			.query(UUID.class)
			.optional();
		postingId.ifPresent(id -> contacts.touch(id, now));
		return postingId.isPresent();
	}

	/** The progress of each posting that has candidates. */
	public Map<UUID, ReferralProgress> progress(Collection<UUID> postingIds) {
		Map<UUID, ReferralProgress> progress = new HashMap<>();
		if (postingIds.isEmpty()) {
			return progress;
		}
		Map<UUID, Set<ReferralState>> states = new HashMap<>();
		jdbc.sql("select distinct posting_id, state from contacts_referral_candidate"
				+ " where posting_id = any(?::uuid[])")
			.param(postingIds.stream().distinct().toArray(UUID[]::new))
			.query((rows, n) -> {
				states.computeIfAbsent(rows.getObject("posting_id", UUID.class), id -> EnumSet.noneOf(ReferralState.class))
					.add(ReferralState.valueOf(rows.getString("state")));
				return null;
			})
			.list();
		states.forEach((postingId, set) -> progress.put(postingId, progressOf(set)));
		return progress;
	}

	/** The postings with a candidate in one of {@code states}. */
	public Set<UUID> postingsInStates(Collection<ReferralState> states) {
		if (states.isEmpty()) {
			return Set.of();
		}
		return new HashSet<>(jdbc
			.sql("select distinct posting_id from contacts_referral_candidate where state = any(?::text[])")
			.param(states.stream().map(ReferralState::name).toArray(String[]::new))
			.query(UUID.class)
			.list());
	}

	static ReferralProgress progressOf(Set<ReferralState> states) {
		if (states.contains(ReferralState.REFERRED)) {
			return ReferralProgress.REFERRED;
		}
		if (states.stream().anyMatch(ReferralState::requested)) {
			return ReferralProgress.REQUESTED;
		}
		if (states.contains(ReferralState.PICKED)) {
			return ReferralProgress.PICKED;
		}
		return ReferralProgress.DECLINED;
	}

	private Optional<ReferralCandidate> touched(int updated, UUID candidateId, Instant at) {
		if (updated == 0) {
			return Optional.empty();
		}
		Optional<ReferralCandidate> candidate = find(candidateId);
		candidate.ifPresent(found -> contacts.touch(found.postingId(), at));
		return candidate;
	}

	private static ReferralCandidate candidate(ResultSet rows, int rowNumber) throws SQLException {
		return new ReferralCandidate(rows.getObject("id", UUID.class), rows.getObject("posting_id", UUID.class),
				rows.getString("name"), rows.getString("role"), rows.getString("profile_url"), rows.getString("notes"),
				ReferralState.valueOf(rows.getString("state")), rows.getTimestamp("state_changed_at").toInstant(),
				rows.getTimestamp("created_at").toInstant(), rows.getTimestamp("updated_at").toInstant());
	}

	private static Timestamp timestamp(Instant instant) {
		return Timestamp.from(instant.truncatedTo(ChronoUnit.MICROS));
	}

	/**
	 * A candidate's fields as stored.
	 * @param name required
	 * @param role {@code null} when none
	 * @param profileUrl an {@code https://} {@code linkedin.com} link; {@code null} when none
	 * @param notes {@code null} when none
	 */
	public record CandidateFields(String name, String role, String profileUrl, String notes) {

		public CandidateFields {
			if (name == null || name.isBlank()) {
				throw new IllegalArgumentException("a referral candidate needs a name");
			}
		}

	}

}
