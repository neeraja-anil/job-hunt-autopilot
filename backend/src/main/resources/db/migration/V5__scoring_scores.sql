-- Scores, owned by scoring (AD-5, AD-16), and the scoring step in the pipeline's step log (AD-22).

-- One row per decided posting, written in the transaction that decides its stage. A posting scored again (a
-- preliminary one given its full description, or a restored one) has its row replaced. Dropped postings keep it.
-- A prefilter exclusion has no score and no model: it records the rule that matched instead.
create table scoring_score (
    id              uuid        primary key,
    posting_id      uuid        not null unique references sourcing_posting (id),
    -- FULL: from the description; PRELIM: title, company and location only
    kind            text        not null check (kind in ('PRELIM', 'FULL')),
    score           int         null check (score between 0 and 100),
    -- the semantic exclusion Claude reported (full scores only); it drops the posting whatever the score
    disqualifier    text        null,
    prefilter_rule  text        null,
    experience_fit  text        null check (experience_fit in ('BELOW', 'WITHIN', 'ABOVE', 'NOT_STATED')),
    insights        text[]      not null default '{}',
    summary         text        null,
    model           text        null,
    profile_version text        not null,
    input_tokens    bigint      not null default 0,
    output_tokens   bigint      not null default 0,
    created_at      timestamptz not null,
    check ((prefilter_rule is null) = (score is not null)),
    check ((score is null) = (model is null)),
    check ((score is null) = (summary is null))
);

-- The posting-level steps join the step log.
alter table pipeline_run_step drop constraint pipeline_run_step_step_check;
alter table pipeline_run_step add constraint pipeline_run_step_step_check check (step in ('COLLECTION', 'SCORING'));
