-- Application email drafts, owned by drafting (AD-7, AD-11, CAP-5); the application each one was sent as, owned by
-- tracking; and the drafting step in the pipeline's step log (AD-22).

-- One draft per posting, made by the drafting step from the trusted application-email template. The generated subject
-- and body never change (the trigger below refuses it); the user's edits live beside them, and Reset clears them. The
-- recipient is never stored: Gmail compose takes the posting's current contact email when the user clicks. Nor is the
-- contact's name: the generated body keeps {first_name} unfilled, and it is filled from the current contact whenever
-- the draft is read or sent. The edits, which may name the contact, are cleared once contacts retention has purged the
-- posting's contact details (DPDP, 90 days).
create table drafting_draft (
    id                uuid        primary key,
    posting_id        uuid        not null unique references sourcing_posting (id),
    -- FREE: the deterministic fact-matching engine (no API key); CLAUDE: Claude chose the facts and bridges
    engine            text        not null check (engine in ('FREE', 'CLAUDE')),
    -- the SHA-256 of candidate-profile.yaml the draft was made with
    profile_version   text        not null,
    -- the profile facts the match points cite, in order
    fact_ids          text[]      not null,
    generated_subject text        not null check (btrim(generated_subject) <> ''),
    generated_body    text        not null check (btrim(generated_body) <> ''),
    -- the user's edits; null when the generated text is used
    edited_subject    text        null check (edited_subject is null or btrim(edited_subject) <> ''),
    edited_body       text        null check (edited_body is null or btrim(edited_body) <> ''),
    created_at        timestamptz not null,
    -- when the user last saved or reset an edit; null when never
    edited_at         timestamptz null,
    -- the draft has an open application sent from it (set by tracking); its edits are then locked
    sent              boolean     not null default false
);

create function drafting_draft_generated_immutable() returns trigger
    language plpgsql as
$$
begin
    if new.id is distinct from old.id
        or new.posting_id is distinct from old.posting_id
        or new.engine is distinct from old.engine
        or new.profile_version is distinct from old.profile_version
        or new.fact_ids is distinct from old.fact_ids
        or new.generated_subject is distinct from old.generated_subject
        or new.generated_body is distinct from old.generated_body
        or new.created_at is distinct from old.created_at then
        raise exception 'drafting_draft generated fields are never changed; only the edits are'
            using errcode = 'restrict_violation';
    end if;
    return new;
end;
$$;

create trigger drafting_draft_generated_only_once
    before update on drafting_draft
    for each row execute function drafting_draft_generated_immutable();

-- The draft an application was sent from ("Open in Gmail"); null for one added by hand or marked applied. A draft has
-- at most one open application (not terminal, not removed), so a second click returns the same one; "Undo applied"
-- (a Withdrawn row) frees the draft for another.
alter table tracking_application add column draft_id uuid null references drafting_draft (id);

create unique index tracking_application_one_open_per_draft on tracking_application (draft_id)
    where draft_id is not null and removed_at is null and status not in ('REJECTED', 'WITHDRAWN', 'NO_RESPONSE');

-- Why a status row was written, such as "Undo applied"; null for an ordinary change. Rows stay insert-only.
alter table tracking_status_history add column note text null;

-- The drafting step joins the step log.
alter table pipeline_run_step drop constraint pipeline_run_step_step_check;
alter table pipeline_run_step add constraint pipeline_run_step_step_check
    check (step in ('COLLECTION', 'SCORING', 'CONTACTS', 'DRAFTING'));
