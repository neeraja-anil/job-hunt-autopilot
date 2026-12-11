package com.jobhunt.scoring.score;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.jobhunt.scoring.ExperienceFit;
import com.jobhunt.scoring.PostingScore;
import com.jobhunt.scoring.ScoreKind;
import com.jobhunt.scoring.ScoringEngine;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The {@code scoring_score} table (AD-5): one row per decided posting, written in the transaction that decides its
 * stage. A posting scored again (a preliminary one given its full description, or a restored one with no usable score)
 * has its row replaced. Dropped postings keep their row (AD-16). {@code user_restored} records that the row's current
 * decision was the user's Restore, and {@code engine} which engine scored it ({@code model} is null for the keyword
 * engine).
 */
@Repository
class ScoreStore {

	private static final String UPSERT = """
			insert into scoring_score (id, posting_id, kind, score, disqualifier, prefilter_rule, experience_fit, insights,
			    summary, model, profile_version, input_tokens, output_tokens, created_at, user_restored, engine)
			values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
			on conflict (posting_id) do update set id = excluded.id, kind = excluded.kind, score = excluded.score,
			    disqualifier = excluded.disqualifier, prefilter_rule = excluded.prefilter_rule,
			    experience_fit = excluded.experience_fit, insights = excluded.insights, summary = excluded.summary,
			    model = excluded.model, profile_version = excluded.profile_version,
			    input_tokens = excluded.input_tokens, output_tokens = excluded.output_tokens,
			    created_at = excluded.created_at, user_restored = excluded.user_restored, engine = excluded.engine""";

	private static final String COLUMNS = "posting_id, kind, score, summary, insights, experience_fit, disqualifier,"
			+ " prefilter_rule, user_restored, engine";

	private final JdbcClient jdbc;

	ScoreStore(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * A prefilter exclusion: no score, no Claude call.
	 * @param engine the engine in force for the step that excluded it
	 */
	void saveExcluded(UUID postingId, ScoreKind kind, String rule, String profileVersion, Instant at,
			ScoringEngine engine) {
		jdbc.sql(UPSERT)
			.params(UUID.randomUUID(), postingId, kind.name(), null, null, rule, null, new String[0], null, null,
					profileVersion, 0L, 0L, timestamp(at), false, engine.name())
			.update();
	}

	/** @param userRestored whether the posting qualifies because the user restored it, whatever the score */
	void saveScore(UUID postingId, ScoreResult score, String profileVersion, Instant at, boolean userRestored) {
		jdbc.sql(UPSERT)
			.params(UUID.randomUUID(), postingId, score.kind().name(), score.score(), score.disqualifier(), null,
					score.experienceFit() == null ? null : score.experienceFit().name(),
					score.insights().toArray(String[]::new), score.summary(), score.model(), profileVersion,
					score.inputTokens(), score.outputTokens(), timestamp(at), userRestored, score.engine().name())
			.update();
	}

	/** The posting's stored score, if it has a row. */
	Optional<PostingScore> find(UUID postingId) {
		return jdbc.sql("select " + COLUMNS + " from scoring_score where posting_id = ?")
			.param(postingId)
			.query(ScoreStore::score)
			.optional();
	}

	/** Records that the stored score's decision is now the user's Restore; the score itself is unchanged. */
	boolean markRestored(UUID postingId) {
		return jdbc.sql("update scoring_score set user_restored = true where posting_id = ?")
			.param(postingId)
			.update() == 1;
	}

	List<PostingScore> scoresFor(Collection<UUID> postingIds) {
		return jdbc.sql("select " + COLUMNS + " from scoring_score where posting_id = any(?)")
			.param(postingIds.toArray(UUID[]::new))
			.query(ScoreStore::score)
			.list();
	}

	private static PostingScore score(ResultSet rows, int rowNumber) throws SQLException {
		Integer score = rows.getObject("score", Integer.class);
		String fit = rows.getString("experience_fit");
		return new PostingScore(rows.getObject("posting_id", UUID.class), ScoreKind.valueOf(rows.getString("kind")),
				score, rows.getString("summary"), insights(rows.getArray("insights")),
				fit == null ? null : ExperienceFit.valueOf(fit), rows.getString("disqualifier"),
				rows.getString("prefilter_rule"), rows.getBoolean("user_restored"),
				ScoringEngine.valueOf(rows.getString("engine")));
	}

	private static List<String> insights(Array array) throws SQLException {
		if (array == null) {
			return List.of();
		}
		try {
			return List.of((String[]) array.getArray());
		}
		finally {
			array.free();
		}
	}

	private static Timestamp timestamp(Instant instant) {
		return Timestamp.from(instant.truncatedTo(ChronoUnit.MICROS));
	}

}
