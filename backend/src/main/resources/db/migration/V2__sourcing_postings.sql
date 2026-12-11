-- The posting store, owned by sourcing (AD-2, AD-3, AD-4, AD-15, AD-17).

-- One row per job: the first record stored is canonical and is never deleted or re-keyed (AD-17). Its fields come
-- from the first source that returned the job. first_seen_at is set at insert and never changes (AD-4).
create table sourcing_posting (
    id                    uuid        primary key,
    url                   text        not null,
    apply_url             text        not null,
    company               text        not null,
    title                 text        not null,
    work_mode             text        not null check (work_mode in ('REMOTE', 'HYBRID', 'ONSITE', 'UNKNOWN')),
    location              text        not null,
    location_restrictions text[]      not null,
    posted_at             timestamptz null,
    date_semantic         text        not null check (date_semantic in ('PUBLISHED', 'UPDATED', 'DATE_ONLY')),
    -- null: preliminary only, until attachFullDescription
    description           text        null,
    salary_text           text        null,
    -- The cross-source dedupe key (lower case, punctuation dropped, company suffixes stripped).
    normalized_company    text        not null,
    normalized_title      text        not null,
    normalized_location   text        not null,
    first_seen_at         timestamptz not null,
    stage                 text        not null check (stage in ('NEW', 'PRELIM_SCORED', 'SCORED', 'CONTACTS_READY',
                                                                'DRAFTED', 'APPLIED', 'DROPPED', 'NEEDS_ATTENTION')),
    drop_reason           text        null check (drop_reason in ('EXCLUDED', 'BELOW_THRESHOLD', 'STALE',
                                                                  'USER_DISMISSED')),
    attempts              int         not null default 0,
    last_error            text        null,
    check ((stage = 'DROPPED') = (drop_reason is not null))
);

-- Duplicates are matched on the normalized key against postings first seen in the last 30 days.
create index sourcing_posting_dedupe_key
    on sourcing_posting (normalized_company, normalized_title, normalized_location, first_seen_at);

-- One credit row per source of a job (AD-15). (source_name, external_id) is unique: a source's job is stored once.
create table sourcing_posting_source (
    id            uuid        primary key,
    posting_id    uuid        not null references sourcing_posting (id),
    source_name   text        not null,
    source_url    text        not null,
    external_id   text        not null,
    posted_at     timestamptz null,
    first_seen_at timestamptz not null,
    unique (source_name, external_id)
);

create index sourcing_posting_source_posting on sourcing_posting_source (posting_id);

-- A source (or watch-list board) whose first successful collection, its baseline, is done (AD-4).
create table sourcing_source_baseline (
    source_key   text        primary key,
    completed_at timestamptz not null
);
