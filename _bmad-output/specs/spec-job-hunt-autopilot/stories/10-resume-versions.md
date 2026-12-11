---
title: 'Resume versions'
type: 'feature'
created: '2026-11-04'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
baseline_commit: '153edf996254e2890c754bb00ecb5fb1b92c1c89'
context:
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-job-hunt-autopilot-2026-11-03/ARCHITECTURE-SPINE.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** The user can't record which resume they sent with an application. CAP-8 needs every application to be able to open the exact resume version chosen when it was sent, byte for byte.

**Approach:** Build the `resumes` module (AD-6):
- an immutable store of uploaded PDFs, kept in a local volume under their SHA-256 hash, with a version list;
- upload, list and open in a new Resumes screen;
- a resume version chosen on each application, defaulting to the latest, which the application detail opens.

## Boundaries & Constraints

**Always:**
- **Storage:**
  - An uploaded file must be a PDF: it starts with `%PDF-` and is at most 10 MB.
  - It is stored once, at `<jobhunt.resumes.dir>/<sha256-hex>.pdf`. The file is written to a temporary file in that directory, then atomically moved into place and made read-only.
  - A `resumes_version` row (hash primary key, label, original file name, size, `uploaded_at` from the platform Clock) records it.
  - A byte-identical re-upload returns the existing version, with 200 instead of 201. Its label and time are unchanged.
- **Immutability:** there is no update or delete path for a stored file or its row: no endpoint, no service method, no SQL. A test asserts that the module exposes none, and a database trigger refuses `UPDATE` and `DELETE` on `resumes_version`.
- **Opening a version:**
  - `GET /api/resumes/{hash}` streams the file as `application/pdf`, with an inline `Content-Disposition` and a sanitized file name.
  - It recomputes the SHA-256 while streaming. If the stored file is missing or its hash doesn't match, it fails with a `ProblemDetail` (500 for a mismatch, 404 for a missing file or an unknown hash) and logs the error.
  - The hash in the path must be 64 lowercase hex characters, so no path from the request ever reaches the filesystem otherwise.
- **List:** `GET /api/resumes` lists versions newest first, with label, file name, size and upload time in IST.
- **Upload:** `POST /api/resumes` is multipart, with `file` plus an optional `label`, which defaults to the file name without `.pdf` and is at most 100 characters. It returns 400 for a non-PDF, an empty file or a file too large, using RFC 9457.
- **Applications:**
  - `tracking` stores `resume_hash` on the application, validated against `resumes`' public API.
  - **Manual add and edit:** offer a resume choice, including "none".
  - **Mark as applied:** defaults to the latest version when one exists.
  - **Application detail:** shows "Resume: <label> (<uploaded date>)" with an Open link.
  - An unknown hash gets a 400.
- **Configuration and deployment:**
  - `jobhunt.resumes.dir` defaults to `../data/resumes` for host runs and to `../data/resumes-dev` under `dev`.
  - Docker Compose mounts a named volume `resumes` at `/app/data/resumes` and sets the property to it.
  - `data/` is git-ignored.
- **API types:** the OpenAPI snapshot and generated TS types are regenerated.

**Human decisions:**
- Story 10 has no checkpoints (stories.yaml), so this spec runs without a stop (user instruction, 2026-11-04).

**Never:**
- Editing, renaming or deleting a stored resume or its row.
- Storing anything other than PDFs.
- Parsing or showing PDF contents.
- Sending a resume anywhere: attaching it to Gmail is the user's step in story 11.
- Serving a file chosen by a path from the request.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Upload | `resume.pdf`, 200 KB, label "Java v3" | 201; file at `<dir>/<hash>.pdf`, read-only; row stored | N/A |
| Re-upload same bytes | Same file, label "again" | 200 with the existing version (label "Java v3") | N/A |
| Not a PDF | `cv.docx` or bytes not starting `%PDF-` | 400 | `ProblemDetail` |
| Too large | 11 MB PDF | 400 | `ProblemDetail` |
| Open | `GET /api/resumes/<hash>` | Same bytes as uploaded, `application/pdf` | N/A |
| Tampered file | Stored file bytes changed on disk | 500, error logged | `ProblemDetail` |
| Missing file | Row exists, file gone | 404, error logged | `ProblemDetail` |
| Bad hash | `GET /api/resumes/../../etc/passwd` or non-hex | 400/404, no filesystem access outside the dir | `ProblemDetail` |
| Mark as applied | Two versions exist | Application's `resume_hash` = latest | N/A |
| Choose on edit | Pick the older version | Saved; detail opens the older file | N/A |
| Unknown hash on edit | Random 64-hex | 400 | `ProblemDetail` |
| No update/delete | SQL `delete from resumes_version` | Refused by trigger | DB error |

</frozen-after-approval>

## Code Map

- `backend/src/main/java/com/jobhunt/resumes/package-info.java` -- no allowed deps; public API at top level (e.g. `ResumeVersions`: `find(hash)`, `latest()`, `list()`), internals in sub-packages (store, controller). `tracking` may depend on `resumes`.
- `backend/src/main/java/com/jobhunt/platform/ClockConfig.java`, `platform/Ist.java` -- time and IST display.
- `backend/src/main/java/com/jobhunt/tracking/user/*`, `store/ApplicationStore.java` -- `resume_hash` already exists on `tracking_application` (V10); wire validation, the Mark-as-applied default, and the detail field (label + date via `resumes` API).
- `backend/src/test/java/com/jobhunt/ArchitectureRulesTest.java` -- add a rule (or a reflection test) that no class in `com.jobhunt.resumes` calls `Files.delete*`/`Files.move` onto an existing target with REPLACE_EXISTING, and no controller in it maps PUT/PATCH/DELETE.
- `backend/src/main/resources/application.yml`, `application-dev.yml` -- `jobhunt.resumes.dir`; `spring.servlet.multipart.max-file-size: 10MB`, `max-request-size: 11MB`.
- `docker-compose.yml` -- named volume `resumes` mounted at `/app/data/resumes`, `JOBHUNT_RESUMES_DIR=/app/data/resumes`; the image must let the app user write there (check `Dockerfile`'s user and create the directory).
- `backend/src/main/resources/db/migration/` -- new `V11__resumes_versions.sql`: `resumes_version` with the trigger; FK `tracking_application.resume_hash → resumes_version(hash)` (added in this migration). Never edit V1–V10.
- `frontend/src/App.tsx` (routes, nav), `Tracker.tsx`, `ApplicationForm.tsx`, `ApplicationDetail.tsx` -- add `Resumes.tsx` (`#/resumes`: upload form with label, list with Open links), a resume `<select>` in the application form, and the detail line.
- `.gitignore` -- `data/`.

## Tasks & Acceptance

**Execution:**
- [x] `V11__resumes_versions.sql`.
- [x] `resumes/**`: store (hash, temp write, atomic move, read-only), service, controller (upload/list/open with hash verification), public API.
- [x] `tracking` resume wiring; frontend Resumes screen, form select, detail line; OpenAPI + types.
- [x] Config, Compose volume, Dockerfile directory, `.gitignore`.
- [x] Tests: IT for every matrix row (Testcontainers + a temp directory); the no-update/delete rule; existing suites green.
- [x] `README.md` -- how to upload, where files live, backing up the volume.

**Acceptance Criteria:**
- Given the daily instance, when the user uploads a resume and marks a posting as applied, then the application shows that resume and Open returns the identical file.
- Given `./mvnw verify` and the frontend build/lint, then all pass.

## Design Notes

Hash-named files make immutability structural: the name *is* the content, so "editing" a resume can only ever create a new version, and a past application's hash can never point at different bytes.

## Verification

**Commands:**
- `cd backend && JAVA_HOME=~/.jdks/temurin-25 ./mvnw verify` -- expected: BUILD SUCCESS.
- `cd frontend && npm run build && npx oxlint` -- expected: success.

## Implementation Notes

- Planning: no checkpoints for story 10; approved without a stop per the user's 2026-11-04 instruction.
- Opening a version reads the file (at most 10 MB) through a `DigestInputStream` and checks the hash before the first byte is sent, rather than streaming straight to the response: a mismatch can then still be answered with a 500 `ProblemDetail` instead of a truncated 200, and the bytes sent are exactly the bytes checked.
- No `Files.delete*` anywhere in `resumes`, temporary files included: the temporary name is fixed per hash (`.<hash>.pdf.part`, under a lock), so an interrupted write is overwritten by the next upload of the same bytes instead of being cleaned up. The ArchUnit rule bans `Files.delete*`, `File.delete`/`renameTo`, any use of `REPLACE_EXISTING` and the `SecureDirectoryStream` deletes/moves in the module; overwrite protection itself is the existence check under the lock plus `Files.move` with no options (a single rename within the directory, which throws `FileAlreadyExistsException` rather than replace; `ATOMIC_MOVE` would replace on Linux, so it is not used), followed by an fsync of the directory. A non-regular entry (symlink, directory) at `<hash>.pdf` is `Corrupt` and never followed; a `NoSuchFileException` while reading is `Missing`; failing to re-apply read-only on an already-stored file is logged and the re-upload still returns the version.
- A byte-identical re-upload whose file is gone writes it again (same bytes, same name), so a lost file can be restored; one whose file was changed on disk is refused with 500 and the file is left as it is.
- A file over 10 MB trips Tomcat's multipart limit; multipart is resolved lazily (`spring.servlet.multipart.resolve-lazily: true`) so it trips while `ResumesController`'s arguments are resolved, and `UploadSizeAdvice` (scoped to that controller) maps `MaxUploadSizeExceededException` to 400 instead of Spring's 413. `Missing` and `UncheckedIOException` during an upload are a 500 `ProblemDetail`. `server.tomcat.max-swallow-size: 32MB` lets Tomcat drain the rest of the refused body; with the 2 MB default the client got a reset connection instead of the 400.
- Mark as applied records the latest version server-side (its endpoint still takes no body); manual add takes an optional `resumeHash` (absent means none; the form defaults to the latest until another is picked, waits for the version list before Submit, and leaves the field out if the list can't load); in an edit an absent `resumeHash` keeps the current one and an explicit `null` clears it (`ApplicationEditRequest.resumeHash` is an `Optional` read by `PresentOrAbsent`, which returns `null` for an absent property since Jackson maps both to `Optional.empty()`). The detail's `resume` (`hash`, `label`, `uploadedAt`) is absent when none, following `RunHealth.lastRun`.
- `jobhunt.resumes.dir` binds as text and becomes a `Path` in `ResumesProperties.path()`: Spring's `String`→`Path` conversion goes through the servlet resource loader in a web context and refuses `../data/resumes-dev` (caught by `PipelineRunIT`'s `dev` instance; `ResumesPropertiesTest` pins it).
- The tests use `jobhunt.resumes.dir=target/test-resumes` by default so no test can write the user's store; `ResumesIT` points it at its own temporary directory (its own context).
- Labels lose control and format (bidi) characters like file names, and the 100 limit counts code points (as Postgres's `char_length`). V11 clears any `tracking_application.resume_hash` naming no version before adding the foreign key. A byte-identical re-upload keeps its original date, so an older file uploaded again does not become the latest; the Resumes notice says so.
- `.gitignore` has `/data/` (the repository's `data/`) rather than `data/`, so no `data` directory deeper in the tree is ignored by accident.

## Spec Change Log

## Review Triage Log

Pass 1 (Blind Hunter B, Edge Case Hunter E, Verification Gap V). Routes: patch / defer / reject.

| # | Finding | Verdict | Evidence | Route |
|---|---------|---------|----------|-------|
| B8, V-o | Leaving `resumeHash` out of an edit clears the recorded resume | high | Absent treated as none, unlike the other fields; erases the CAP-8 record | patch |
| B9, E1, E-claim | Add form submitted while versions load (or after a load error) saves no resume | medium | Submit enabled; `versions[0]?.hash ?? ''` | patch |
| B5, E2, E3 | Non-regular entry at `<hash>.pdf`, disk errors, or a file vanishing mid-read give a bare 500 or the wrong status | low | Only `Corrupt` is mapped; `NoSuchFileException` lands in the generic catch | patch |
| E4 | `makeReadOnly` on an existing file owned by another uid fails the re-upload | low | Direct catch-and-log | patch |
| B10, E5, E6, V-o | Labels keep control/bidi characters (log forging) and are counted in UTF-16 units | medium | `label` only trims; DB counts code points | patch |
| E7 | V11's foreign key fails on rows with an unknown `resume_hash` | low | No UI could set one, but a direct null-out before the FK is safe | patch |
| B2, B3, V-o, E8 | `ATOMIC_MOVE` replaces on Linux; the rule and README overclaim | medium | Protection is a JVM-local check; use a no-replace move and soften the claims | patch |
| B4 | Directory not fsynced after the move | low | Direct | patch |
| B1 | Host and Docker runs share the daily DB but not the store | medium | Default profile points at the daily DB; README must warn | patch (docs) |
| B6 | Re-uploading an older resume doesn't make it the latest | low | Byte-identical upload keeps the old time; document and say so in the notice | patch |
| B7 | Volume restore steps leave a root-owned volume and assume the project name | medium | App can't write after restore | patch (docs) |
| B11 | Global upload-size advice inside `resumes` | low | Scope it to the resumes controller | patch |
| B12 | `ResumeVersion` doesn't mirror the DB checks | low | DB enforces them; a bug fails loudly | reject |
| B13 | No reconciliation of files and rows; no startup check | low | Orphans are harmless and deleting them is banned; a missing volume shows on Open | reject |
| B14 | Missing tests: concurrent uploads, symlinks, oversized requests, absent `resumeHash`, migrations scan | low | Absent `resumeHash` and the symlink case covered with their fixes; others guard-only | patch (partial) |
| V1 | Non-ASCII download name branch untested | gap | Pre-verified | patch |
| V2 | Frontend resume wiring untested | gap | Pre-verified; no frontend harness (deferred since story 7) | defer |
| E9 | `formatSize` shows "1024 KB" | low | Direct | patch |
