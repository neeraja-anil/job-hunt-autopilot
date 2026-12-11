-- Hiring contacts, owned by contacts (AD-5, AD-20), and the contacts step in the pipeline's step log (AD-22).

-- One row per contact of a posting. The contacts step records the contacts its sources published (PUBLISHED, with
-- the source's name), then those a deterministic regex finds in the description (EXTRACTED); the user adds, edits
-- and deletes contacts of their own (USER), and may edit or delete the others. A value already recorded for the
-- posting, in any origin, is not recorded again. Emails are lower-cased; phones are digits with an optional leading
-- '+'. The 90-day retention job deletes these rows (the user's DPDP decision, 2026-11-04).
create table contacts_contact (
    id          uuid        primary key,
    posting_id  uuid        not null references sourcing_posting (id),
    origin      text        not null check (origin in ('PUBLISHED', 'EXTRACTED', 'USER')),
    -- the source that published it; set only for PUBLISHED
    source_name text        null,
    name        text        null,
    role        text        null,
    -- an https:// link, such as a LinkedIn profile the user found
    profile_url text        null,
    email       text        null,
    phone       text        null,
    created_at  timestamptz not null,
    updated_at  timestamptz not null,
    check (num_nonnulls(name, role, profile_url, email, phone) > 0),
    check ((origin = 'PUBLISHED') = (source_name is not null))
);

create index contacts_contact_posting on contacts_contact (posting_id);

-- Per posting: the user's "not found" and the last contact activity, which the retention job reads. Retention deletes
-- the contacts, never this row, so "not found" is kept and the step never records contacts for the posting again.
create table contacts_posting_state (
    posting_id       uuid        primary key references sourcing_posting (id),
    -- when the user marked that no contact could be found; null when not marked (or undone)
    not_found_at     timestamptz null,
    -- set whenever a contact is recorded, added, edited or deleted, or "not found" is set
    last_activity_at timestamptz not null,
    -- when retention last deleted the posting's contact details; null when never. A purge is due again only after
    -- new activity, so an already-purged posting is not selected again.
    purged_at        timestamptz null
);

create index contacts_posting_state_last_activity on contacts_posting_state (last_activity_at);

-- Values the user deleted (or edited away) from a PUBLISHED or EXTRACTED contact, so the contacts step does not record
-- them again when the posting comes back to SCORED (Restore, Retry). value_key is the step's dedupe key ("EMAIL:<email>"
-- or "PHONE:<national number>"); retention deletes these rows with the contacts.
create table contacts_suppressed_value (
    posting_id uuid        not null references sourcing_posting (id),
    value_key  text        not null,
    created_at timestamptz not null,
    primary key (posting_id, value_key)
);

-- The contacts step joins the step log.
alter table pipeline_run_step drop constraint pipeline_run_step_step_check;
alter table pipeline_run_step add constraint pipeline_run_step_step_check
    check (step in ('COLLECTION', 'SCORING', 'CONTACTS'));
