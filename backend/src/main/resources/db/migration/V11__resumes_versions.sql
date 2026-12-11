-- Resume versions, owned by resumes (AD-6, CAP-8).

-- One row per stored PDF, keyed by the SHA-256 of its bytes. The file lives at <jobhunt.resumes.dir>/<hash>.pdf,
-- read-only. A byte-identical re-upload finds this row and changes nothing. Rows are only ever inserted: the trigger
-- below refuses UPDATE and DELETE, so a past application's hash always names the same label, time and bytes.
create table resumes_version (
    -- lowercase hex SHA-256 of the file's bytes; also its file name
    hash          text        primary key check (hash ~ '^[0-9a-f]{64}$'),
    label         text        not null check (btrim(label) <> '' and char_length(label) <= 100),
    -- the uploaded file's name, without any directory part
    original_name text        not null check (btrim(original_name) <> ''),
    size_bytes    bigint      not null check (size_bytes > 0 and size_bytes <= 10485760),
    -- from the platform Clock
    uploaded_at   timestamptz not null
);

create index resumes_version_newest on resumes_version (uploaded_at desc, hash);

create function resumes_version_immutable() returns trigger
    language plpgsql as
$$
begin
    raise exception 'resumes_version rows are never updated or deleted (% refused)', tg_op
        using errcode = 'restrict_violation';
end;
$$;

create trigger resumes_version_insert_only
    before update or delete on resumes_version
    for each row execute function resumes_version_immutable();

-- The resume an application was sent with (V10 left the column unconstrained until this module existed). Nothing
-- wrote it before this story, but a value naming no stored version would stop the constraint: it is cleared first.
update tracking_application set resume_hash = null
    where resume_hash is not null and resume_hash not in (select hash from resumes_version);

alter table tracking_application
    add constraint tracking_application_resume_hash_fkey foreign key (resume_hash) references resumes_version (hash);
