package com.jobhunt.scoring.score;

import com.jobhunt.sourcing.PostingForScoring;

/** One scoring engine: a full score when the posting has a description, otherwise a preliminary one. */
interface Scorer {

	ScoreResult score(PostingForScoring posting);

}
