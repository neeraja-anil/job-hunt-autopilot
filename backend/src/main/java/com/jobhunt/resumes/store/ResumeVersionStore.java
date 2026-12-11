package com.jobhunt.resumes.store;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

import com.jobhunt.resumes.ResumeVersion;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The {@code resumes_version} table, the only code that touches it. It only inserts and reads: the database also
 * refuses to update or delete a row (V11).
 */
@Repository
public class ResumeVersionStore {

	private static final String COLUMNS = "hash, label, original_name, size_bytes, uploaded_at";

	private static final String NEWEST_FIRST = " order by uploaded_at desc, hash";

	private final JdbcClient jdbc;

	ResumeVersionStore(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Records {@code version} unless a row with its hash exists, which is then left as it is.
	 * @return {@code true} when this call inserted it
	 */
	public boolean insertIfAbsent(ResumeVersion version) {
		return jdbc.sql("insert into resumes_version (" + COLUMNS + ") values (?, ?, ?, ?, ?)"
				+ " on conflict (hash) do nothing")
			.params(version.hash(), version.label(), version.fileName(), version.sizeBytes(),
					Timestamp.from(version.uploadedAt().truncatedTo(ChronoUnit.MICROS)))
			.update() == 1;
	}

	public Optional<ResumeVersion> find(String hash) {
		if (!ResumeVersion.validHash(hash)) {
			return Optional.empty();
		}
		return jdbc.sql("select " + COLUMNS + " from resumes_version where hash = ?")
			.param(hash)
			.query(ResumeVersionStore::row)
			.optional();
	}

	public Optional<ResumeVersion> latest() {
		return jdbc.sql("select " + COLUMNS + " from resumes_version" + NEWEST_FIRST + " limit 1")
			.query(ResumeVersionStore::row)
			.optional();
	}

	public List<ResumeVersion> list() {
		return jdbc.sql("select " + COLUMNS + " from resumes_version" + NEWEST_FIRST)
			.query(ResumeVersionStore::row)
			.list();
	}

	private static ResumeVersion row(ResultSet rows, int rowNumber) throws SQLException {
		return new ResumeVersion(rows.getString("hash"), rows.getString("label"), rows.getString("original_name"),
				rows.getLong("size_bytes"), rows.getTimestamp("uploaded_at").toInstant());
	}

}
