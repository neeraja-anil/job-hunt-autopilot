-- The free keyword scoring engine (story 6b): each score row records which engine scored it (AD-16).

-- Every row scored so far was Claude's: the default backfills them, then is dropped so that every new row names its
-- engine. A prefilter exclusion records the engine in force when it was excluded.
alter table scoring_score add column engine text not null default 'CLAUDE'
    check (engine in ('CLAUDE', 'KEYWORD'));
alter table scoring_score alter column engine drop default;

-- A keyword score has no model. Claude rows keep V5's rule (a score has a model, an exclusion has none); the
-- "score null <=> summary null" and prefilter checks are unchanged. scoring_score_check1 is V5's second unnamed
-- table check, "(score is null) = (model is null)".
alter table scoring_score drop constraint scoring_score_check1;
alter table scoring_score add constraint scoring_score_model_check
    check (case engine when 'KEYWORD' then model is null else (score is null) = (model is null) end);
