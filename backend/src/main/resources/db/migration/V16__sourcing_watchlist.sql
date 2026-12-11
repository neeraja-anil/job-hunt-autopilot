-- The watch list of company ATS boards (story 15, CAP-12, AD-19), owned by sourcing. Company names and board tokens
-- only: no personal data.

-- One row per board. Only sourcing writes it: the user through /api/sourcing/watchlist, and sourcing itself for
-- boards found in pasted links (APPLY_URL) and name-guess proposals (NAME_GUESS). A REMOVED or REJECTED board is kept,
-- so it is never added or proposed automatically again. The last_* columns describe the board's latest fetch (a
-- Run's, or the probe's for a proposal); its baseline is sourcing_source_baseline's '{ats}:{token}' row (AD-4).
create table sourcing_watchlist_company (
    id                 uuid        primary key,
    company            text        not null,
    normalized_company text        not null,
    ats_type           text        not null check (ats_type in ('GREENHOUSE', 'LEVER', 'ASHBY', 'WORKABLE')),
    board_token        text        not null check (board_token ~ '^[a-z0-9][a-z0-9._-]{0,99}$'),
    status             text        not null check (status in ('ACTIVE', 'PROPOSED', 'REJECTED', 'REMOVED')),
    origin             text        not null check (origin in ('USER', 'APPLY_URL', 'NAME_GUESS')),
    created_at         timestamptz not null,
    updated_at         timestamptz not null,
    last_fetched_at    timestamptz null,
    last_job_count     int         null,
    last_error         text        null,
    unique (ats_type, board_token)
);

create index sourcing_watchlist_company_normalized on sourcing_watchlist_company (normalized_company);

-- Companies from pasted postings with no board link, waiting for the name-guess probe at the start of a full Run's
-- collection. A company is probed once: its row stays, with probed_at set.
create table sourcing_watchlist_probe (
    normalized_company text        primary key,
    company            text        not null,
    queued_at          timestamptz not null,
    probed_at          timestamptz null
);

create index sourcing_watchlist_probe_queued on sourcing_watchlist_probe (queued_at) where probed_at is null;
