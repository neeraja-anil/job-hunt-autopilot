package com.jobhunt.scoring.score;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.jobhunt.scoring.PostingScore;
import com.jobhunt.scoring.ScoreQueries;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** {@link ScoreQueries} on {@code scoring_score}. Query-only. */
@Service
class ScoreQueryService implements ScoreQueries {

	private final ScoreStore scores;

	ScoreQueryService(ScoreStore scores) {
		this.scores = scores;
	}

	@Override
	@Transactional(readOnly = true)
	public Map<UUID, PostingScore> scoresFor(Collection<UUID> postingIds) {
		List<UUID> ids = postingIds.stream().filter(Objects::nonNull).distinct().toList();
		if (ids.isEmpty()) {
			return Map.of();
		}
		return scores.scoresFor(ids).stream().collect(Collectors.toMap(PostingScore::postingId, Function.identity()));
	}

}
