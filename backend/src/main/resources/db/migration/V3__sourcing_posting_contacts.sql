-- Contacts a source publishes for a posting in a structured place, such as Infopark's company card (AD-2, AD-20).
-- Owned by sourcing; the contacts step (story 8) reads them first. Rows are kept per canonical posting: a
-- cross-source duplicate adds its contacts here, and a value already stored for the posting is not stored again.
-- The 90-day DPDP purge (story 8) must cover this table.
create table sourcing_posting_contact (
    id            uuid        primary key,
    posting_id    uuid        not null references sourcing_posting (id),
    -- the source that published the contact
    source_name   text        not null,
    kind          text        not null check (kind in ('EMAIL', 'PHONE')),
    -- normalized: lower-cased email, or digits with an optional leading '+'
    value         text        not null,
    first_seen_at timestamptz not null,
    -- its btree also serves lookups by posting_id
    unique (posting_id, kind, value)
);
