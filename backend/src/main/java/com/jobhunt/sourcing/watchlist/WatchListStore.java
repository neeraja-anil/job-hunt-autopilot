package com.jobhunt.sourcing.watchlist;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.jobhunt.sourcing.source.AtsType;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The {@code sourcing_watchlist_company} and {@code sourcing_watchlist_probe} tables: the only code that writes them
 * (AD-19). Every write joins the caller's transaction when there is one.
 */
@Repository
class WatchListStore {

	private static final String COLUMNS = "id, company, normalized_company, ats_type, board_token, status, origin,"
			+ " created_at, updated_at, last_fetched_at, last_job_count, last_error";

	private final JdbcClient jdbc;

	WatchListStore(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** The boards in {@code status}, by company, then ATS and token. */
	List<WatchedCompany> withStatus(WatchStatus status) {
		return jdbc.sql("select " + COLUMNS + " from sourcing_watchlist_company where status = ?"
				+ " order by normalized_company, company, ats_type, board_token")
			.param(status.name())
			.query(WatchListStore::row)
			.list();
	}

	Optional<WatchedCompany> find(UUID id) {
		return jdbc.sql("select " + COLUMNS + " from sourcing_watchlist_company where id = ?")
			.param(id)
			.query(WatchListStore::row)
			.optional();
	}

	Optional<WatchedCompany> find(AtsType ats, String token) {
		return jdbc.sql("select " + COLUMNS + " from sourcing_watchlist_company where ats_type = ? and board_token = ?")
			.params(ats.name(), token)
			.query(WatchListStore::row)
			.optional();
	}

	/** Whether any board of this company is on the list, in any status. */
	boolean companyListed(String normalizedCompany) {
		return jdbc.sql("select exists (select 1 from sourcing_watchlist_company where normalized_company = ?)")
			.param(normalizedCompany)
			.query(Boolean.class)
			.single();
	}

	/**
	 * Inserts a board, unless one with its {@code (ats_type, board_token)} is there already.
	 * @return whether it was inserted
	 */
	boolean insert(String company, String normalizedCompany, AtsType ats, String token, WatchStatus status,
			WatchOrigin origin, Instant now, Integer jobCount) {
		Timestamp at = timestamp(now);
		return jdbc.sql("insert into sourcing_watchlist_company (" + COLUMNS + ")"
				+ " values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, null) on conflict (ats_type, board_token) do nothing")
			.params(UUID.randomUUID(), company, normalizedCompany, ats.name(), token, status.name(), origin.name(), at,
					at, jobCount == null ? null : at, jobCount)
			.update() == 1;
	}

	/**
	 * Moves a board from {@code from} to {@code to}, by compare-and-set; a non-null {@code origin} or {@code company}
	 * replaces the stored one.
	 * @return whether it moved
	 */
	boolean move(UUID id, WatchStatus from, WatchStatus to, WatchOrigin origin, String company,
			String normalizedCompany, Instant now) {
		return jdbc.sql("update sourcing_watchlist_company set status = ?, origin = coalesce(?, origin),"
				+ " company = coalesce(?, company), normalized_company = coalesce(?, normalized_company),"
				+ " updated_at = ? where id = ? and status = ?")
			.params(to.name(), origin == null ? null : origin.name(), company, normalizedCompany, timestamp(now), id,
					from.name())
			.update() == 1;
	}

	/** Records a board's latest fetch: its job count when it succeeded, its error when it failed. */
	void recordFetch(AtsType ats, String token, Instant at, Integer jobCount, String error) {
		jdbc.sql("update sourcing_watchlist_company set last_fetched_at = ?, last_job_count = ?, last_error = ?"
				+ " where ats_type = ? and board_token = ?")
			.params(timestamp(at), jobCount, error, ats.name(), token)
			.update();
	}

	/** Forgets a board's baseline (AD-4), so its next fetch is a baseline again. */
	void forgetBaseline(String baselineKey) {
		jdbc.sql("delete from sourcing_source_baseline where source_key = ?").param(baselineKey).update();
	}

	/** Queues a company for the name-guess probe, unless it was queued (or probed) before. */
	void enqueueProbe(String normalizedCompany, String company, Instant now) {
		jdbc.sql("insert into sourcing_watchlist_probe (normalized_company, company, queued_at) values (?, ?, ?)"
				+ " on conflict (normalized_company) do nothing")
			.params(normalizedCompany, company, timestamp(now))
			.update();
	}

	/** Up to {@code limit} companies waiting for the probe, oldest queued first. */
	List<QueuedCompany> queuedForProbe(int limit) {
		return jdbc.sql("select normalized_company, company from sourcing_watchlist_probe where probed_at is null"
				+ " order by queued_at, normalized_company limit ?")
			.param(limit)
			.query((rs, n) -> new QueuedCompany(rs.getString("normalized_company"), rs.getString("company")))
			.list();
	}

	void markProbed(String normalizedCompany, Instant now) {
		jdbc.sql("update sourcing_watchlist_probe set probed_at = ? where normalized_company = ?")
			.params(timestamp(now), normalizedCompany)
			.update();
	}

	/** A company waiting for the probe. */
	record QueuedCompany(String normalizedCompany, String company) {
	}

	private static WatchedCompany row(ResultSet rs, int rowNum) throws SQLException {
		int jobs = rs.getInt("last_job_count");
		Integer jobCount = rs.wasNull() ? null : jobs;
		return new WatchedCompany(rs.getObject("id", UUID.class), rs.getString("company"),
				rs.getString("normalized_company"), AtsType.valueOf(rs.getString("ats_type")),
				rs.getString("board_token"), WatchStatus.valueOf(rs.getString("status")),
				WatchOrigin.valueOf(rs.getString("origin")), instant(rs, "created_at"), instant(rs, "updated_at"),
				instant(rs, "last_fetched_at"), jobCount, rs.getString("last_error"));
	}

	private static Instant instant(ResultSet rs, String column) throws SQLException {
		Timestamp value = rs.getTimestamp(column);
		return value == null ? null : value.toInstant();
	}

	private static Timestamp timestamp(Instant at) {
		return Timestamp.from(at.truncatedTo(ChronoUnit.MICROS));
	}

}
