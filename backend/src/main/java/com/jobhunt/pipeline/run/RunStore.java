package com.jobhunt.pipeline.run;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.jobhunt.pipeline.RunHistory;
import com.jobhunt.pipeline.RunKind;
import com.jobhunt.pipeline.RunStatus;
import com.jobhunt.pipeline.RunSummary;
import com.jobhunt.pipeline.RunSummary.RunSourceSummary;
import com.jobhunt.pipeline.RunTrigger;
import com.jobhunt.sourcing.CollectionReport.SourceResult;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * The {@code pipeline_run}, {@code pipeline_run_source} and {@code pipeline_run_step} tables (AD-22). Every write is
 * a short transaction of its own; nothing holds a transaction open for a Run. Also the read-only {@link RunHistory}.
 */
@Repository
class RunStore implements RunHistory {

	private static final String RUN_COLUMNS = "id, kind, trigger, status, started_at, finished_at, error, llm_calls,"
			+ " llm_input_tokens, llm_output_tokens";

	private final JdbcClient jdbc;

	RunStore(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** Stores a Run as {@link RunStatus#RUNNING}; {@code postingIds} is {@code null} for a full Run. */
	void insertRunning(UUID id, RunKind kind, RunTrigger trigger, Collection<UUID> postingIds, Instant startedAt) {
		UUID[] ids = postingIds == null ? null : postingIds.toArray(UUID[]::new);
		jdbc.sql("insert into pipeline_run (id, kind, trigger, posting_ids, started_at, status)"
				+ " values (?, ?, ?, ?, ?, 'RUNNING')")
			.params(id, kind.name(), trigger.name(), ids, timestamp(startedAt))
			.update();
	}

	/** Finishes a Run that is still running; a Run already finished is left as it is. */
	boolean finish(UUID id, RunStatus status, String error, Instant finishedAt) {
		if (status == RunStatus.RUNNING) {
			throw new IllegalArgumentException("A Run finishes with a final status");
		}
		return jdbc.sql("update pipeline_run set status = ?, error = ?, finished_at = ? where id = ? and status = 'RUNNING'")
			.params(status.name(), error, timestamp(finishedAt), id)
			.update() == 1;
	}

	@Transactional
	void insertSources(UUID runId, List<SourceResult> sources) {
		for (SourceResult source : sources) {
			jdbc.sql("insert into pipeline_run_source (id, run_id, source_name, fetched, new_postings, eligible, error)"
					+ " values (?, ?, ?, ?, ?, ?, ?)")
				.params(UUID.randomUUID(), runId, source.source(), source.fetched(), source.inserted(), source.eligible(),
						source.error())
				.update();
		}
	}

	void insertStep(UUID runId, StepAttempt attempt) {
		jdbc.sql("insert into pipeline_run_step (id, run_id, step, posting_id, stage_before, stage_after, outcome, error,"
				+ " started_at, finished_at) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")
			.params(UUID.randomUUID(), runId, attempt.step().name(), attempt.postingId(), attempt.stageBefore(),
					attempt.stageAfter(), attempt.outcome().name(), attempt.error(), timestamp(attempt.startedAt()),
					timestamp(attempt.finishedAt()))
			.update();
	}

	/** One posting attempt: its step row and its Claude usage added to the Run's totals, together. */
	@Transactional
	void recordAttempt(UUID runId, StepAttempt attempt, int llmCalls, long inputTokens, long outputTokens) {
		if (llmCalls > 0 || inputTokens > 0 || outputTokens > 0) {
			addLlmUsage(runId, llmCalls, inputTokens, outputTokens);
		}
		insertStep(runId, attempt);
	}

	/** Adds Claude usage to a Run's totals (AD-22). */
	void addLlmUsage(UUID runId, int calls, long inputTokens, long outputTokens) {
		jdbc.sql("update pipeline_run set llm_calls = llm_calls + ?, llm_input_tokens = llm_input_tokens + ?,"
				+ " llm_output_tokens = llm_output_tokens + ? where id = ?")
			.params(calls, inputTokens, outputTokens, runId)
			.update();
	}

	/** The Claude calls a Run has made so far; 0 for an unknown Run. */
	int llmCalls(UUID runId) {
		return jdbc.sql("select llm_calls from pipeline_run where id = ?")
			.param(runId)
			.query(Integer.class)
			.optional()
			.orElse(0);
	}

	/** Start time and status of every full Run started at or after {@code since}. */
	List<StartedRun> fullRunsStartedSince(Instant since) {
		return jdbc.sql("select started_at, status from pipeline_run where kind = 'FULL' and started_at >= ?"
				+ " order by started_at")
			.param(timestamp(since))
			.query((rows, n) -> new StartedRun(instant(rows, "started_at"), RunStatus.valueOf(rows.getString("status"))))
			.list();
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<RunSummary> lastFullRun() {
		return withSources(jdbc.sql("select " + RUN_COLUMNS + " from pipeline_run where kind = 'FULL'"
				+ " order by started_at desc, id limit 1")
			.query(RunStore::run)
			.list()).stream().findFirst();
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<RunSummary> find(UUID runId) {
		return withSources(jdbc.sql("select " + RUN_COLUMNS + " from pipeline_run where id = ?")
			.param(runId)
			.query(RunStore::run)
			.list()).stream().findFirst();
	}

	@Override
	@Transactional(readOnly = true)
	public List<RunSummary> lastFinishedFullRuns(int limit) {
		return withSources(jdbc.sql("select " + RUN_COLUMNS + " from pipeline_run r where kind = 'FULL'"
				+ " and status <> 'RUNNING' and exists (select 1 from pipeline_run_source s where s.run_id = r.id)"
				+ " order by started_at desc, id limit ?")
			.param(limit)
			.query(RunStore::run)
			.list());
	}

	@Override
	public boolean anyRunning() {
		return jdbc.sql("select exists (select 1 from pipeline_run where status = 'RUNNING')")
			.query(Boolean.class)
			.single();
	}

	/** Marks every Run still {@link RunStatus#RUNNING} as {@link RunStatus#FAILED} with the given error. */
	int failAllRunning(String error, Instant finishedAt) {
		return jdbc.sql("update pipeline_run set status = 'FAILED', error = ?, finished_at = ? where status = 'RUNNING'")
			.params(error, timestamp(finishedAt))
			.update();
	}

	/** Deletes finished Runs started before {@code cutoff}, with their source and step rows (cascade). */
	int deleteFinishedStartedBefore(Instant cutoff) {
		return jdbc.sql("delete from pipeline_run where started_at < ? and status <> 'RUNNING'")
			.param(timestamp(cutoff))
			.update();
	}

	private List<RunSummary> withSources(List<RunRow> runs) {
		if (runs.isEmpty()) {
			return List.of();
		}
		Map<UUID, List<RunSourceSummary>> sources = new LinkedHashMap<>();
		runs.forEach(run -> sources.put(run.id(), new ArrayList<>()));
		jdbc.sql("select run_id, source_name, fetched, new_postings, eligible, error from pipeline_run_source"
				+ " where run_id = any(?) order by source_name")
			.param(sources.keySet().toArray(UUID[]::new))
			.query((rows, n) -> {
				sources.get(rows.getObject("run_id", UUID.class))
					.add(new RunSourceSummary(rows.getString("source_name"), rows.getInt("fetched"),
							rows.getInt("new_postings"), rows.getInt("eligible"), rows.getString("error")));
				return null;
			})
			.list();
		return runs.stream()
			.map(run -> new RunSummary(run.id(), run.kind(), run.trigger(), run.status(), run.startedAt(),
					run.finishedAt(), run.error(), run.llmCalls(), run.llmInputTokens(), run.llmOutputTokens(),
					sources.get(run.id())))
			.toList();
	}

	private static RunRow run(ResultSet rows, int rowNumber) throws SQLException {
		return new RunRow(rows.getObject("id", UUID.class), RunKind.valueOf(rows.getString("kind")),
				RunTrigger.valueOf(rows.getString("trigger")), RunStatus.valueOf(rows.getString("status")),
				instant(rows, "started_at"), instant(rows, "finished_at"), rows.getString("error"),
				rows.getInt("llm_calls"), rows.getLong("llm_input_tokens"), rows.getLong("llm_output_tokens"));
	}

	private static Instant instant(ResultSet rows, String column) throws SQLException {
		Timestamp value = rows.getTimestamp(column);
		return value == null ? null : value.toInstant();
	}

	private static Timestamp timestamp(Instant instant) {
		return instant == null ? null : Timestamp.from(instant.truncatedTo(ChronoUnit.MICROS));
	}

	/** A full Run's start and status, as the due-check rule reads it. */
	record StartedRun(Instant startedAt, RunStatus status) {
	}

	private record RunRow(UUID id, RunKind kind, RunTrigger trigger, RunStatus status, Instant startedAt,
			Instant finishedAt, String error, int llmCalls, long llmInputTokens, long llmOutputTokens) {
	}

}
