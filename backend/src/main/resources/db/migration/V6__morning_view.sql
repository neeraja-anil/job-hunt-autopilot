-- The morning view (story 7): user Dismiss and Restore (AD-3, AD-13, AD-16, AD-18).

-- sourcing: when the user last restored the posting (DROPPED -> NEW). A restored posting qualifies whatever its score:
-- scoring skips the prefilter and the threshold for it. null: never restored.
alter table sourcing_posting add column restored_at timestamptz null;

-- The morning view lists postings by stage, first seen in the last 24 hours or 7 days.
create index sourcing_posting_stage_first_seen on sourcing_posting (stage, first_seen_at);

-- scoring: the decision on this row was a user Restore, not the threshold.
alter table scoring_score add column user_restored boolean not null default false;

-- pipeline: a Restore starts a targeted Run.
alter table pipeline_run drop constraint pipeline_run_trigger_check;
alter table pipeline_run add constraint pipeline_run_trigger_check
    check (trigger in ('CRON', 'DUE_CHECK', 'MANUAL', 'RESTORE'));
