-- Referral candidates, owned by contacts (AD-20, CAP-6), and their notes and messages, owned by drafting (AD-11).

-- People at a posting's company the user picked to ask for a referral, found by hand through the LinkedIn People
-- searches the detail page links to (nothing is fetched, AD-9). The user sets the state, any state from any state,
-- and each change records its time. Every write counts as contact activity for the posting, so the 90-day retention
-- job deletes these rows with the posting's contacts (the user's DPDP decision, 2026-11-04).
create table contacts_referral_candidate (
    id               uuid        primary key,
    posting_id       uuid        not null references sourcing_posting (id),
    name             text        not null check (btrim(name) <> ''),
    role             text        null,
    -- an https:// linkedin.com profile link; null when none
    profile_url      text        null,
    notes            text        null,
    state            text        not null
        check (state in ('PICKED', 'NOTE_SENT', 'CONNECTED', 'MESSAGE_SENT', 'REFERRED', 'DECLINED')),
    -- when the state was last set (to the state it has now)
    state_changed_at timestamptz not null,
    created_at       timestamptz not null,
    updated_at       timestamptz not null
);

create index contacts_referral_candidate_posting on contacts_referral_candidate (posting_id);

create index contacts_referral_candidate_state on contacts_referral_candidate (state);

-- When retention last deleted referral candidates of the posting; the detail page then says they were removed after
-- 90 days, until new contact activity.
alter table contacts_posting_state add column candidates_purged_at timestamptz null;

-- One draft per referral candidate: the connection note (message-templates.md §2, at most 199 characters) and the
-- follow-up message (§3), filled from the posting and the profile. The generated texts never change (the trigger below
-- refuses it); "regenerate" replaces the whole row. They hold no name: {first_name} is stored unfilled and filled from
-- the candidate's current name whenever the draft is read. The user's edits, which may name the person, live beside
-- them, and the drafting retention job clears them once the candidate is deleted. candidate_id has no foreign key, so
-- a deleted candidate's draft stays until then.
create table drafting_referral_draft (
    id                uuid        primary key,
    candidate_id      uuid        not null unique,
    posting_id        uuid        not null references sourcing_posting (id),
    -- FREE: the deterministic fact matching (no API key); CLAUDE: Claude wrote the match point's bridge
    engine            text        not null check (engine in ('FREE', 'CLAUDE')),
    -- the SHA-256 of candidate-profile.yaml the draft was made with
    profile_version   text        not null,
    -- the profile fact the message's match point cites
    fact_id           text        not null,
    -- null when the note cannot fit in 199 characters; note_problem then says so and the user writes it by hand
    generated_note    text        null check (generated_note is null or btrim(generated_note) <> ''),
    note_problem      text        null,
    generated_message text        not null check (btrim(generated_message) <> ''),
    -- the user's edits; null when the generated text is used
    edited_note       text        null check (edited_note is null or (btrim(edited_note) <> ''
        and char_length(edited_note) <= 199)),
    edited_message    text        null check (edited_message is null or btrim(edited_message) <> ''),
    created_at        timestamptz not null,
    -- when the user last saved or reset an edit; null when never
    edited_at         timestamptz null,
    check ((generated_note is null) = (note_problem is not null))
);

create index drafting_referral_draft_posting on drafting_referral_draft (posting_id);

create function drafting_referral_draft_generated_immutable() returns trigger
    language plpgsql as
$$
begin
    if new.id is distinct from old.id
        or new.candidate_id is distinct from old.candidate_id
        or new.posting_id is distinct from old.posting_id
        or new.engine is distinct from old.engine
        or new.profile_version is distinct from old.profile_version
        or new.fact_id is distinct from old.fact_id
        or new.generated_note is distinct from old.generated_note
        or new.note_problem is distinct from old.note_problem
        or new.generated_message is distinct from old.generated_message
        or new.created_at is distinct from old.created_at then
        raise exception 'drafting_referral_draft generated fields are never changed; only the edits are'
            using errcode = 'restrict_violation';
    end if;
    return new;
end;
$$;

create trigger drafting_referral_draft_generated_only_once
    before update on drafting_referral_draft
    for each row execute function drafting_referral_draft_generated_immutable();
