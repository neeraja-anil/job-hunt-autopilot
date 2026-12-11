package com.jobhunt.tracking.noresponse;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.stereotype.Component;

/**
 * The No-response job's own lock (AD-22), distinct from the pipeline's: a Postgres session-level advisory lock, held on
 * one dedicated connection for the job's whole run, with no transaction open. It holds across app instances, and
 * Postgres frees it when the holding connection dies, so a crash never leaves the job locked.
 */
@Component
public class NoResponseLock {

	/** The advisory lock key: "jobhunt" in ASCII, then this lock's number, 2 (the pipeline lock is 1). */
	public static final long KEY = 0x6A6F6268756E7402L;

	private static final Logger log = LoggerFactory.getLogger(NoResponseLock.class);

	private final DataSource dataSource;

	NoResponseLock(DataSource dataSource) {
		this.dataSource = dataSource;
	}

	/** Takes the lock if it is free, without waiting ({@code pg_try_advisory_lock}); empty when it is held. */
	Optional<Held> tryAcquire() {
		Connection connection = connect();
		try (PreparedStatement statement = connection.prepareStatement("select pg_try_advisory_lock(?)")) {
			statement.setLong(1, KEY);
			if (singleBoolean(statement)) {
				return Optional.of(new Held(connection));
			}
			close(connection);
			return Optional.empty();
		}
		catch (SQLException | RuntimeException ex) {
			close(connection);
			throw new DataAccessResourceFailureException("Could not try the No-response lock: " + ex.getMessage(), ex);
		}
	}

	private Connection connect() {
		try {
			Connection connection = dataSource.getConnection();
			// Session-level lock, no transaction: each statement commits on its own.
			connection.setAutoCommit(true);
			return connection;
		}
		catch (SQLException ex) {
			throw new DataAccessResourceFailureException(
					"Could not get a connection for the No-response lock: " + ex.getMessage(), ex);
		}
	}

	private static boolean singleBoolean(PreparedStatement statement) throws SQLException {
		try (ResultSet rows = statement.executeQuery()) {
			return rows.next() && rows.getBoolean(1);
		}
	}

	private static void close(Connection connection) {
		try {
			connection.close();
		}
		catch (SQLException ex) {
			log.debug("Closing the No-response lock connection failed: {}", ex.getMessage());
		}
	}

	/** The held lock. {@link #close()} releases it and returns the connection; calling it again does nothing. */
	static final class Held implements AutoCloseable {

		private final Connection connection;

		private final AtomicBoolean released = new AtomicBoolean();

		private Held(Connection connection) {
			this.connection = connection;
		}

		@Override
		public void close() {
			if (!released.compareAndSet(false, true)) {
				return;
			}
			try (PreparedStatement statement = connection.prepareStatement("select pg_advisory_unlock(?)")) {
				statement.setLong(1, KEY);
				if (!singleBoolean(statement)) {
					log.error("The No-response lock was not held by its connection when released");
				}
			}
			catch (SQLException ex) {
				// Postgres frees a session's locks when the session ends. Abort the physical connection so the pool
				// never hands out a session that may still hold the lock.
				log.warn("Releasing the No-response lock failed; aborting its connection: {}", ex.getMessage());
				try {
					connection.abort(Runnable::run);
				}
				catch (SQLException | RuntimeException abortFailed) {
					log.warn("Aborting the No-response lock connection failed: {}", abortFailed.getMessage());
				}
			}
			finally {
				NoResponseLock.close(connection);
			}
		}

	}

}
