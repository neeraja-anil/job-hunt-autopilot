-- Runs and their step log, owned by pipeline (AD-3, AD-13, AD-22). Kept for 90 days: deleting a Run deletes its
-- source and step rows with it.

-- One row per Run, inserted when the Run starts (it then holds the pipeline lock) and finished once.
create table pipeline_run (
    id                uuid        primary key,
    kind              text        not null check (kind in ('FULL', 'TARGETED')),
    trigger           text        not null check (trigger in ('CRON', 'DUE_CHECK', 'MANUAL')),
    -- the postings a targeted Run works on; null for a full Run
    posting_ids       uuid[]      null,
    started_at        timestamptz not null,
    finished_at       timestamptz null,
    status            text        not null check (status in ('RUNNING', 'SUCCESS', 'PARTIAL', 'FAILED')),
    error             text        null,
    llm_calls         int         not null default 0,
    llm_input_tokens  bigint      not null default 0,
    llm_output_tokens bigint      not null default 0,
    check ((kind = 'TARGETED') = (posting_ids is not null)),
    check ((status = 'RUNNING') = (finished_at is null))
);

-- The due-check reads today's full Runs; run health reads the latest Runs.
create index pipeline_run_kind_started on pipeline_run (kind, started_at);
create index pipeline_run_started on pipeline_run (started_at);

-- What the collection step did per source, in one Run.
create table pipeline_run_source (
    id           uuid primary key,
    run_id       uuid not null references pipeline_run (id) on delete cascade,
    source_name  text not null,
    fetched      int  not null,
    new_postings int  not null,
    eligible     int  not null,
    -- why the source failed; null when it succeeded
    error        text null,
    unique (run_id, source_name)
);

-- Every step attempt of a Run (AD-22). Run-wide steps, such as collection, have no posting.
create table pipeline_run_step (
    id           uuid        primary key,
    run_id       uuid        not null references pipeline_run (id) on delete cascade,
    step         text        not null check (step in ('COLLECTION')),
    posting_id   uuid        null,
    stage_before text        null,
    stage_after  text        null,
    outcome      text        not null check (outcome in ('SUCCESS', 'PARTIAL', 'FAILED')),
    error        text        null,
    started_at   timestamptz not null,
    finished_at  timestamptz not null
);

create index pipeline_run_step_run on pipeline_run_step (run_id);
