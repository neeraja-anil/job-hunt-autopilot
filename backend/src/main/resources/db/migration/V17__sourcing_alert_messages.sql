-- Job-alert emails consumed by the `alerts` source (story 16, CAP-14, AD-2, AD-8), owned by sourcing. Only the
-- Message-ID and what was found are kept: never the body, the subject or any address.
--
-- A row is written in the same transaction as the postings parsed from that email, so an email whose postings were not
-- stored is read again on the next Run. An email in which no job was recognized is stored too, with 0 postings.
create table sourcing_alert_message (
    message_id     text        primary key check (message_id <> ''),
    site           text        not null check (site in ('linkedin', 'indeed', 'naukri')),
    received_at    timestamptz not null,
    postings_found int         not null check (postings_found >= 0),
    consumed_at    timestamptz not null
);
