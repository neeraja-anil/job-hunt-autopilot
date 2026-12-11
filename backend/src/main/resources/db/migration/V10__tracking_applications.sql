-- Applications and their status history, owned by tracking (AD-5, CAP-7, CAP-15).

-- One row per application. It snapshots the job (company, title, link, work mode, location) so an application added
-- by hand, with no posting, looks like a linked one, and later posting changes never alter what the user applied to.
-- posting_id is null when it matches no posting. Removal is a soft delete (removed_at): the row is hidden from every
-- view and never deleted; removing it also clears its contact fields. The contact fields are cleared by the 90-day
-- retention job (the user's DPDP decision, 2026-11-04), which records contact_removed_at.
create table tracking_application (
    id                 uuid        primary key,
    posting_id         uuid        null references sourcing_posting (id),
    company            text        not null check (btrim(company) <> ''),
    title              text        not null check (btrim(title) <> ''),
    -- an http(s) link to the job; null when none was given
    job_url            text        null,
    work_mode          text        not null check (work_mode in ('REMOTE', 'HYBRID', 'ONSITE', 'UNKNOWN')),
    location           text        null,
    -- the IST calendar date the user applied
    applied_at         date        not null,
    channel            text        not null check (channel in ('EMAIL', 'PORTAL', 'BOTH')),
    -- the SHA-256 of the resume version sent (story 10); null when none was recorded
    resume_hash        text        null,
    contact_name       text        null,
    contact_role       text        null,
    -- lower-cased
    contact_email      text        null,
    -- plain text, never a tel: or WhatsApp link
    contact_phone      text        null,
    -- the user found no hiring contact
    contact_not_found  boolean     not null default false,
    -- when the contact fields last changed (create, Mark as applied, an edit that changes them); retention keeps them
    -- 90 days from the later of this and the latest status change
    contact_updated_at timestamptz not null,
    -- when retention, or removing the application, cleared the contact fields; null when never
    contact_removed_at timestamptz null,
    status             text        not null check (status in ('APPLIED', 'REFERRAL_REQUESTED', 'REFERRED', 'REPLIED',
                                                              'INTERVIEWING', 'OFFER', 'REJECTED', 'WITHDRAWN',
                                                              'NO_RESPONSE')),
    created_at         timestamptz not null,
    updated_at         timestamptz not null,
    removed_at         timestamptz null,
    check (not (contact_not_found and num_nonnulls(contact_name, contact_role, contact_email, contact_phone) > 0))
);

-- At most one open application per posting: not terminal and not removed (AD-5). Removing one, or moving it to a
-- terminal status, frees the slot.
create unique index tracking_application_one_open_per_posting on tracking_application (posting_id)
    where posting_id is not null and removed_at is null and status not in ('REJECTED', 'WITHDRAWN', 'NO_RESPONSE');

create index tracking_application_listed on tracking_application (applied_at desc, created_at desc)
    where removed_at is null;

-- Every status an application has had, the first written at creation. Rows are only ever inserted: the trigger below
-- refuses UPDATE and DELETE, so what happened can never be rewritten. No cascade: applications are never deleted.
create table tracking_status_history (
    id             uuid        primary key,
    application_id uuid        not null references tracking_application (id),
    status         text        not null check (status in ('APPLIED', 'REFERRAL_REQUESTED', 'REFERRED', 'REPLIED',
                                                          'INTERVIEWING', 'OFFER', 'REJECTED', 'WITHDRAWN',
                                                          'NO_RESPONSE')),
    actor          text        not null check (actor in ('USER', 'SYSTEM')),
    changed_at     timestamptz not null,
    -- insertion order, so two changes at the same instant still read newest first
    seq            bigint      generated always as identity
);

create index tracking_status_history_application on tracking_status_history (application_id, changed_at, seq);

create function tracking_status_history_immutable() returns trigger
    language plpgsql as
$$
begin
    raise exception 'tracking_status_history rows are never updated or deleted (% refused)', tg_op
        using errcode = 'restrict_violation';
end;
$$;

create trigger tracking_status_history_append_only
    before update or delete on tracking_status_history
    for each row execute function tracking_status_history_immutable();
