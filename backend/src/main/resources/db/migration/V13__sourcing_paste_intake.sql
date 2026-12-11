-- Paste a posting or attach a description (story 12, CAP-11): PostingIntake (AD-2, AD-17) and its targeted Runs
-- (AD-13).

-- sourcing: a job pasted as text only has no URL. Only a paste may lack one: its source row is checked here. A posting
-- may lack its url and apply_url only when its first source row is a paste (PostingIntakeService is the only writer of
-- such postings; a posting's url never changes, so a collected duplicate credited later never changes it either), and
-- then it lacks both.
alter table sourcing_posting alter column url drop not null;
alter table sourcing_posting alter column apply_url drop not null;
alter table sourcing_posting add constraint sourcing_posting_url_both_or_neither
    check ((url is null) = (apply_url is null));

alter table sourcing_posting_source alter column source_url drop not null;
alter table sourcing_posting_source add constraint sourcing_posting_source_url_only_paste_may_lack
    check (source_url is not null or source_name = 'paste');

-- pipeline: a paste and an attached description each start a targeted Run.
alter table pipeline_run drop constraint pipeline_run_trigger_check;
alter table pipeline_run add constraint pipeline_run_trigger_check
    check (trigger in ('CRON', 'DUE_CHECK', 'MANUAL', 'RESTORE', 'PASTE', 'ATTACH'));
