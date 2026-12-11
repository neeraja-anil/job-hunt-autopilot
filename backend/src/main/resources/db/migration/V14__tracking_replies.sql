-- Replies (story 13, CAP-9), owned by tracking. "Mark replied" records the IST date a reply came and who sent it;
-- marking again overwrites both, and "Clear reply" sets both back to null. Either both are set or neither is.
-- replied_by names a person, so it is personal data (DPDP): removing the application, or the 90-day retention job,
-- clears both with the contact fields. Recording or clearing a reply is the user's activity: reply_updated_at counts
-- toward retention like the latest USER status change and the last contact change.
alter table tracking_application
    add column reply_received_at date        null,
    add column replied_by        text        null,
    -- when the user last recorded or cleared a reply; null when never
    add column reply_updated_at  timestamptz null,
    add constraint tracking_application_reply_both_or_neither
        check ((reply_received_at is null) = (replied_by is null)),
    add constraint tracking_application_replied_by_length
        check (replied_by is null or char_length(btrim(replied_by)) between 1 and 200);

-- The "Got reply" view: shown applications with a reply, newest reply first.
create index tracking_application_replied on tracking_application (reply_received_at desc, created_at desc)
    where removed_at is null and reply_received_at is not null;

-- The 21-day No-response job reads each awaiting application's latest history row through
-- tracking_status_history_application (application_id, changed_at, seq); this narrows the applications it starts from.
create index tracking_application_awaiting_reply on tracking_application (id)
    where removed_at is null and status in ('APPLIED', 'REFERRAL_REQUESTED', 'REFERRED');
