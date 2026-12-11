package com.jobhunt.pipeline.run;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.stereotype.Component;

/**
 * The one pipeline lock (AD-13): a Postgres session-level advisory lock, held on one dedicated connection for a
 * Run's whole duration, with no transaction open. It holds across app instances, and Postgres frees it when the
 * holding connection dies, so a crash never leaves the pipeline locked.
 */
@Component
public class PipelineLock {

	/** The advisory lock key: "jobhunt" in ASCII, then the pipeline lock's number, 1. */
	public static final long KEY = 0x6A6F6268756E7401L;

	private static final Logger log = LoggerFactory.getLogger(PipelineLock.class);

	private final DataSource dataSource;

	/** The statement of a blocking {@link #acquire()} in progress, so shutdown can cancel the wait. */
	private final AtomicReference<PreparedStatement> waiting = new AtomicReference<>();

	PipelineLock(DataSource dataSource) {
		this.dataSource = dataSource;
	}

	/** Takes the lock if it is free, without waiting ({@code pg_try_advisory_lock}). */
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
			throw failure("Could not try the pipeline lock", ex);
		}
	}

	/** Waits until the lock is free, then takes it ({@code pg_advisory_lock}). */
	Held acquire() {
		Connection connection = connect();
		try (PreparedStatement statement = connection.prepareStatement("select pg_advisory_lock(?)")) {
			statement.setLong(1, KEY);
			waiting.set(statement);
			try (ResultSet ignored = statement.executeQuery()) {
				return new Held(connection);
			}
			finally {
				waiting.set(null);
			}
		}
		catch (SQLException | RuntimeException ex) {
			close(connection);
			throw failure("Could not wait for the pipeline lock", ex);
		}
	}

	/** Cancels a blocking {@link #acquire()} in progress, so a shutdown does not wait for the active Run. */
	void cancelWaiting() {
		PreparedStatement statement = waiting.getAndSet(null);
		if (statement != null) {
			try {
				statement.cancel();
			}
			catch (SQLException ex) {
				log.debug("Cancelling the wait for the pipeline lock failed: {}", ex.getMessage());
			}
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
			throw failure("Could not get a connection for the pipeline lock", ex);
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
			log.debug("Closing the pipeline lock connection failed: {}", ex.getMessage());
		}
	}

	private static DataAccessResourceFailureException failure(String message, Exception cause) {
		return new DataAccessResourceFailureException(message + ": " + cause.getMessage(), cause);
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
					log.error("The pipeline lock was not held by its connection when released");
				}
			}
			catch (SQLException ex) {
				// Postgres frees a session's locks when the session ends. Abort the physical connection so the pool
				// never hands out a session that may still hold the lock.
				log.warn("Releasing the pipeline lock failed; aborting its connection: {}", ex.getMessage());
				try {
					connection.abort(Runnable::run);
				}
				catch (SQLException | RuntimeException abortFailed) {
					log.warn("Aborting the pipeline lock connection failed: {}", abortFailed.getMessage());
				}
			}
			finally {
				PipelineLock.close(connection);
			}
		}

	}

}
