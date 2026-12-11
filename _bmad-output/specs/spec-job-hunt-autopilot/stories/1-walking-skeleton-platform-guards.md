---
title: 'Walking skeleton and platform guards'
type: 'feature'
created: '2026-11-03'
status: 'done'
route: 'dispatch'
baseline_commit: '58e5605ed1d86ee0327c36e3a4939d88a835846a'
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-job-hunt-autopilot-2026-11-03/ARCHITECTURE-SPINE.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** No code exists. Every later story needs one deployable app, enforced module boundaries, and the platform guards (clock, the single outbound HTTP client, LLM and mailbox ports). Without them, each story would invent its own.

**Approach:** Scaffold a Spring Boot 4.1.2 / Java 25 Modulith backend and a Vite react-ts frontend. Run both with Postgres 18.6 under Docker Compose on 127.0.0.1. Ship a status page that shows the generated-types API path working end to end. Encode AD-1, AD-9, AD-13 and AD-14 as build-failing tests.

## Boundaries & Constraints

**Always:**
- Ten module packages `com.jobhunt.{platform,profile,sourcing,scoring,contacts,drafting,resumes,tracking,pipeline,inbox}`, each with `package-info.java` declaring `allowedDependencies` exactly as the spine's module graph. `platform` is a Modulith shared module.
- Outbound HTTP goes only through the `platform` client. It refuses every hop, initial request and each redirect, whose host belongs to an assisted-only domain (AD-9 list).
- Requests are rejected with 403 `ProblemDetail` when the Host header's host is not `localhost`/`127.0.0.1`. Non-GET/HEAD requests are also rejected when an `Origin` header names any other host. No CORS configuration.
- Compose binds every published port to `127.0.0.1`. Secrets come only from `.env`; `.env.example` holds names only.
- Pinned: Boot 4.1.2, Modulith BOM 2.1.2 (imported separately), springdoc 3.2.0, jsoup 1.24.1, ArchUnit 1.5.1, Testcontainers 2.0.5 (Boot-managed; `testcontainers-postgresql` and `testcontainers-junit-jupiter` artifacts), Postgres 18.6, React 19.3.x, Vite 8.3.x, TypeScript 7.0.x.

**Never:**
- No feature tables or endpoints beyond the status endpoint. No Anthropic SDK, IMAP or scheduler code. Ports are interfaces plus test fakes only.
- No login, no `0.0.0.0` binds, no SMTP `Transport` anywhere.
- No hand-written frontend API types.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Allowed fetch | GET `https://api.himalayas.app/jobs/api` | Response returned | N/A |
| Assisted host | `https://in.linkedin.com/jobs`, `https://www.naukri.com`, `https://uk.indeed.co.uk` | Refused before any socket opens | `AssistedSiteBlockedException` naming host |
| Redirect into assisted | Allowed URL → 302 `https://lnkd.in/x` | Refused at that hop | Same exception |
| Look-alike host | `https://notlinkedin.com`, `https://linkedin.com.evil.io` | Allowed (registrable domain differs) | N/A |
| Redirect loop | > 5 hops | Stops | `TooManyRedirectsException` |
| Foreign Host | `Host: 192.168.1.5:8080` | 403 | ProblemDetail |
| Foreign Origin | POST, `Origin: https://evil.example` | 403 | ProblemDetail |
| Local Origin | POST, `Origin: http://localhost:5173` | Passes guard | N/A |

**Decisions (human, 2026-11-03):**
- JDK: install Eclipse Temurin 25 as a user-level tarball under `~/.jdks/` (no sudo, system JDKs untouched). Run `./mvnw` with `JAVA_HOME` pointing there; the README documents it.
- Scope: keep the full spec (~2,270 tokens) rather than splitting off the frontend and type pipeline.

</frozen-after-approval>

## Code Map

Greenfield: only `_bmad-output/` and `.gitignore` exist. Free ports: 8080, 5432, 5173.

- `.gitignore` -- extend; keep existing entries
- `backend/` -- new Maven project (wrapper from start.spring.io, Java 25)
- `frontend/` -- new `create-vite` react-ts app
- Module graph (allowedDependencies): sourcing→profile; scoring→sourcing,profile; contacts→sourcing,profile; drafting→sourcing,contacts,profile; tracking→sourcing,drafting,contacts,resumes; pipeline→sourcing,scoring,contacts,drafting; inbox→sourcing,scoring,contacts,drafting,tracking,pipeline; profile, resumes→none

## Tasks & Acceptance

**Execution:**
- [x] `~/.jdks/temurin-25/` -- fetch the latest Temurin 25 JDK tarball from Adoptium, verify its SHA-256 checksum, extract it; outside the repo -- build prerequisite
- [x] `backend/pom.xml` + wrapper -- web, validation, data-jpa, flyway (+postgresql), actuator, modulith core/test, springdoc, guava (`InternetDomainName` registrable domains), archunit-junit5, Testcontainers; `java.version` 25 -- dependency baseline
- [x] `backend/src/main/java/com/jobhunt/JobHuntApplication.java` + ten `package-info.java` -- `@Modulithic(sharedModules="platform")`, graph above
- [x] `backend/src/main/java/com/jobhunt/platform/` -- `ClockConfig` (UTC `Clock` bean); `http/OutboundHttp` interface + `JdkOutboundHttp` (redirects NEVER, manual follow ≤5, denylist per hop, http/https only); `http/AssistedSiteDenylist`; `llm/LlmPort`, `llm/LlmUse {SCORING, DRAFTING, EXTRACTION}`; `mail/MailboxPort`; `web/LocalOnlyRequestFilter`; `status/StatusController` (`GET /api/platform/status` → profile, database UP/DOWN) -- platform guards
- [x] `backend/src/main/resources/application.yml`, `application-local.yml`, `application-dev.yml`, `db/migration/.gitkeep` -- ProblemDetails on; `dev` uses DB `jobhunt_dev` with `jobhunt.scheduler.enabled` and `jobhunt.mailbox.enabled` false
- [x] `backend/src/test/java/com/jobhunt/` -- `ModularityTests` (`verify()` + Documenter off), `ArchitectureRulesTest`, `AssistedSiteDenylistTest`, `JdkOutboundHttpTest` (local stub server for redirects), `LocalOnlyRequestFilterTest`, `StatusIT` (Testcontainers), `OpenApiSnapshotTest`; fakes `FakeLlmPort`, `FakeMailboxPort`, `FakeOutboundHttp` -- covers the matrix
- [x] `frontend/` -- `gen:api` (openapi-typescript from `src/api/openapi.json` → `src/api/schema.d.ts`, run in `prebuild`), `openapi-fetch` client, `App.tsx` status page, Vite proxy `/api`→`127.0.0.1:8080`
- [x] `Dockerfile`, `docker-compose.yml`, `db/init/01-dev-db.sql`, `.env.example`, `README.md` -- node → maven-temurin-25 → temurin-25-jre build with dist copied into `static/`; postgres volume at `/var/lib/postgresql` (18+ layout); `chmod 600 .env` note
- [x] `.gitignore` -- add `frontend/src/api/schema.d.ts`

**Acceptance Criteria:**
- Given a class outside `platform` calling `Instant.now()`, `HttpClient.newBuilder()`, `RestClient.builder()`, `WebClient.builder()`, `Jsoup.connect` or `jakarta.mail`, when `ArchitectureRulesTest` runs against a test fixture package, then it reports the violation. `jakarta.mail.Transport` fails it in any package.
- Given `sourcing` importing `tracking`, when `ModularityTests` runs, then it fails.
- Given a controller change, when `OpenApiSnapshotTest` runs without `-Dopenapi.write=true`, then it fails until `frontend/src/api/openapi.json` is regenerated.
- Given `.env` filled, when `docker compose up --build`, then `http://localhost:8080` shows status UP with profile `local`, and neither 8080 nor 5432 is reachable from another host's IP.

## Design Notes

TS 7 vs openapi-typescript 7.13.0 (peer `typescript ^5.x`): add npm `overrides` so openapi-typescript resolves `typescript ~5.9`, keeping TS 7 for the app. Verify `npm ci` and `gen:api` succeed. If overrides can't nest the peer, install `typescript-5` as an npm alias and run codegen through it; record which in Implementation Notes.

Denylist matching: take `InternetDomainName.from(host).topPrivateDomain()`. It's blocked if it equals a listed domain, or if its first label is `indeed` (any TLD).

## Verification

**Commands:**
- `cd backend && JAVA_HOME=~/.jdks/temurin-25 ./mvnw verify` -- expected: all tests pass, including Testcontainers
- `cd frontend && npm ci && npm run build && npx oxlint` -- expected: success; `schema.d.ts` generated
- `docker compose up -d --build && curl -s localhost:8080/api/platform/status` -- expected: `UP`, profile `local`
- `curl -s -o /dev/null -w '%{http_code}' -H 'Host: evil' localhost:8080/api/platform/status` -- expected: `403`

## Implementation Notes

- **JDK:** Temurin 25.0.5+8 (`OpenJDK25U-jdk_x64_linux_hotspot_25.0.5_8.tar.gz`) at `~/.jdks/temurin-25`; SHA-256 `68982529…d7fb` matched both the Adoptium API and the published `.sha256.txt`.
- **TS 7 vs openapi-typescript:** npm `overrides` cannot nest a peer dependency (ERESOLVE: the peer must be satisfied at the root, where TS 7 lives), and TS 7 no longer ships the classic compiler API anyway. Used the fallback: `typescript-5` = `npm:typescript@~5.9.3` alias, with `gen:api` run as `node --import ./scripts/use-typescript-5.mjs …/openapi-typescript/bin/cli.js`. The hook resolves bare `typescript` imports to `typescript-5` in the codegen process only. An `overrides` entry (`openapi-typescript > typescript: "$typescript"`) remains only to quiet the install-time peer check. `npm ci`, `gen:api`, `npm run build` and `npx oxlint` all succeed.
- **Modulith shared + subpackages:** Modulith implicitly allows a shared module's *unnamed* interface only, which for a closed module is its base package. `platform` is therefore `Type.OPEN`, so `platform.http` / `llm` / `mail` are usable from every module without adding `platform` to any `allowedDependencies`. Each module's `allowedDependencies` matches the spine exactly (`profile`, `resumes`, `platform` = `{}`). `ModularityTests` asserts the declared graph, `verify()`, a sourcing→tracking probe that fails, and a probe showing platform ports are allowed. Probes are test-only classes imported through a custom `ImportOption`.
- **Modulith Moments** (pulled in by `spring-modulith-starter-core`) is excluded, since it is scheduler code. Initializr picked Modulith 2.1.1; it is pinned to 2.1.2 as the spec requires. Guava 33.7.2-jre (33.8.0 was released yesterday).
- **ArchUnit rules** run as plain JUnit tests against production classes and against `com.jobhunt.archfixture` / `com.jobhunt.platform.archfixture` fixtures. Each fixture must trip only its intended rule. The rules go a little beyond the AC list: they also ban any no-arg `java.time.*.now()` and `Clock.system*()`, the `org.springframework.web.client` / `http.client` / reactive client packages, `URL.openConnection/openStream`, and the Angus/`com.sun.mail` SMTP packages. `spring-webflux` and `jakarta.mail-api` are on the **test** classpath only, for the fixtures.
- **Denylist:** a dot-boundary suffix match against the listed domains, plus the registrable domain from both `topPrivateDomain()` and `topDomainUnderRegistrySuffix()`, with the `indeed.*` first-label rule applied to either. IP literals, `localhost` and empty hosts are not assisted. `JdkOutboundHttp` also drops `Authorization`/`Cookie` headers on cross-host redirects.
- **Local-only guard:** reads the `Host` header itself and rejects a missing one. `Origin: null` or an unparseable Origin on non-GET/HEAD counts as foreign. `[::1]` is rejected, since only `localhost`/`127.0.0.1` are allowed.
- **Binding without 0.0.0.0:** `server.address: 127.0.0.1` in `application.yml` covers runs on the host. In Compose, `SERVER_ADDRESS: app` binds Tomcat to the container's own network address (the service name resolves to it), so the `127.0.0.1:8080:8080` mapping works and no wildcard address appears anywhere.
- `jobhunt.scheduler.enabled` / `jobhunt.mailbox.enabled` default to `false` (so tests run with them off), are `true` in `local`, and `false` in `dev`. Nothing reads them yet.
- **Verified:** `./mvnw verify` (108 surefire + 6 failsafe tests). `docker compose up -d --build` returned `{"profile":"local","database":"UP"}`; `Host: evil` returned 403; a foreign-Origin POST returned 403; `ss` showed only `127.0.0.1:8080` and `127.0.0.1:5432`; both ports were unreachable on the LAN IP; `jobhunt_dev` was created. The `dev` profile ran from the host against `jobhunt_dev` on loopback. The Vite proxy passed the guard. Mutation checks: dropping `OPEN`, dropping the denylist call, adding a main-code sourcing→tracking import plus `Instant.now()`, and adding a controller mapping each failed the intended test. The verification stack used a throwaway project and env file, and was removed with `down -v`.
- **Known:** `npm audit` reports 3 moderate advisories (minimatch via `@redocly/openapi-core` in openapi-typescript, dev-only codegen). Maven prints harmless 401 warnings for two Flyway community repositories declared in Flyway's POM.

## Spec Change Log

## Review Triage Log

Pass 1 (blind-hunter BH, edge-case-hunter EC, verification-gap VG). No intent_gap or bad_spec, so no loopback.

| # | Finding | Verdict | Evidence | Route |
|---|---|---|---|---|
| BH1 | Client can fetch loopback/private/link-local addresses (SSRF) | low | Real: `requireFetchable` checks only scheme and denylist. But URLs come only from fixed adapters (spine AD-2), story 16 never follows email links, and responses stay local, so there is no exfil path. Fix adds resolve-time guards and breaks the loopback stub tests | rejected |
| BH2 | IP literals bypass the AD-9 denylist | false | https to an IP fails hostname verification against the site's certificate. The http site redirects to its named host, which `requireAllowed` checks at that hop | rejected |
| BH3, EC3 | Unbounded body buffering, and no deadline covering the body | medium | `ofByteArray()` buffers everything. `HttpRequest.timeout` only bounds "response not received", so a stalled body can hang a Run (CAP-3) | patch |
| BH4, EC4, VG-o2 | Credentials kept on same-host https→http or port-change redirect | medium | `sameHost` compares `getHost()` only, so `Authorization`/`Cookie` go out in cleartext after a downgrade | patch |
| BH5, EC9, EC10 | Time rule misses `now(ZoneId)`, legacy clocks and method references | medium | Rule requires a zero-arg `now`, and `callMethodWhere` ignores `JavaMethodReference`. Story 5 will plausibly write `LocalDate.now(ZoneId.of("Asia/Kolkata"))` | patch |
| BH6, EC10, EC11, VG-o3 | HTTP/mail bans miss jsoup sessions, `Jsoup.parse(URL,int)`, `HttpConnection`, `URL.getContent`, `Socket`, `HttpURLConnection`, `org.springframework.mail`, and method references | medium | Real: each compiles outside `platform` with the build green. Story 4 (jsoup) is the first consumer | patch |
| BH7 | README test commands chain `cd` and fail when pasted as one block | low | Second `cd frontend` runs from `backend/`. Direct fix with subshells (story Verification is not edited) | patch |
| BH8 | `jobhunt.*.enabled` flags have no reader or validation | low | True, but nothing consumes them until stories 5 and 16, which will bind them. Fix adds a class and test | rejected |
| BH9 | `MailboxPort.fetchAlerts(Set)` is a weak contract, and the fake NPEs on a null Message-ID | low | Port has no adapter. Story 16 owns its shape and can change it. Fix is a redesign | rejected |
| BH10 | No CI workflow, so guards run only locally | low | "Build" in the README means `./mvnw verify`, which enforces them. Adding CI infrastructure is beyond a correction | rejected |
| BH11 | Docker build uses Maven 3.9 rather than wrapper 3.10.0, and base images float | low | Verified: wrapper pins 3.10.0, image uses `maven:3.9`. Direct fix: build with `./mvnw` and pin exact image tags | patch |
| BH12 | `app` service has no healthcheck | low | True. Nothing waits on `app`, and a probe needs `Host: localhost` handling. Added complexity, rarely needed | rejected |
| BH13, VG5 | Frontend status-page logic has no tests | low | No test runner in `frontend/`. VG filed defer: a harness belongs with the first real screen (story 7) | defer |
| BH14 | Status page drops the ProblemDetail `detail` | low | Cosmetic. Needs OpenAPI problem-response annotations | rejected |
| BH15 | `HttpClient` is never closed on context shutdown | low | Java 21+ `HttpClient` is `AutoCloseable` and keeps selector threads. Direct fix: implement `AutoCloseable` | patch |
| EC1, VG-o1 | Restricted or invalid header escapes as raw `IllegalArgumentException` | low | `headers.forEach(request::setHeader)` sits before the `try`, which breaks the `OutboundHttpException` contract | patch |
| EC2 | Null `uri`/`headers` give an NPE | false | No caller passes null. A loud NPE on unreachable input is correct behavior | rejected |
| EC5 | Custom auth headers (`X-Api-Key`) survive cross-host redirects | low | No source passes custom auth headers (Adzuna, deferred, uses query params). Allowlist changes semantics | rejected |
| EC6 | `OutboundResponse` with mixed-case header keys misses `header()`/charset lookup | low | Public compact constructor does not normalize. Direct fix: lower-case keys there | patch |
| EC7 | `isAssisted((String) null)` NPEs | false | Only caller is `isAssisted(URI)`, which guards a null host | rejected |
| EC8 | `Origin` check accepts any localhost port | low | Frozen intent defines foreign Origin by host. Only the user's own local services share that host | rejected |
| EC12 | `pg_isready` passes during initdb's socket-only temp server, so the app starts too early | low | Real for the first `up`. `restart: unless-stopped` recovers. Direct fix: `-h 127.0.0.1` | patch |
| EC13 | `FakeOutboundHttp` accepts schemes and hostless URIs the real client rejects | low | Tests could pass against the fake for invalid URIs. Direct fix: share the scheme/host check | patch |
| VG1 | `bodyAsString` charset decoding untested | gap | Pre-verified: only ASCII UTF-8 stubs exist, so a broken `charset()` still passes | patch |
| VG2 | Credential stripping pinned only for `Authorization` | gap | Pre-verified: no test sends `Cookie`/`Proxy-Authorization` | patch |
| VG3 | `isValid()==false` → DOWN branch untested | gap | Pre-verified: neither test reaches that branch | patch |
| VG4 | Loopback-only binding has no automated check | gap | Pre-verified: deleting `server.address` keeps tests green. Patch the host-run part; Compose mappings stay a documented manual check | patch |
