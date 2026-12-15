package com.jobhunt.ats.scan;

import static com.jobhunt.ats.scan.AtsVocabularyTest.VOCABULARY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.jobhunt.ats.scan.Tailoring.Addition;
import com.jobhunt.ats.scan.Tailoring.Gap;
import com.jobhunt.ats.scan.Tailoring.Placement;
import com.jobhunt.ats.scan.Tailoring.Source;
import com.jobhunt.profile.CandidateProfile.Fact;
import com.jobhunt.resumes.ResumeTextUnavailableException;
import com.jobhunt.resumes.ResumeTexts;
import com.jobhunt.resumes.ResumeVersion;
import com.jobhunt.resumes.ResumeVersions;
import com.jobhunt.sourcing.DropReason;
import com.jobhunt.sourcing.PostingCredit;
import com.jobhunt.sourcing.PostingDetail;
import com.jobhunt.sourcing.PostingPage;
import com.jobhunt.sourcing.PostingQueries;
import com.jobhunt.sourcing.PostingSearch;
import com.jobhunt.sourcing.PostingView;
import com.jobhunt.sourcing.Stage;
import com.jobhunt.sourcing.WorkMode;
import org.junit.jupiter.api.Test;

/**
 * Every row of story 18's and story 19's I/O matrices, on the scan service with in-memory postings, versions and
 * texts.
 */
class AtsScanServiceTest {

	private final Postings postings = new Postings();

	private final Resumes resumes = new Resumes();

	/** Profile facts that back some skills: a list of stores, a piece of work, and a list of languages. */
	static final List<Fact> FACTS = List.of(new Fact("databases", "PostgreSQL, MySQL and Redis."),
			new Fact("events", "Built event pipelines with Apache Kafka for order tracking."),
			new Fact("languages", "Services in Golang and Java."));

	private final AtsScanService service = new AtsScanService(postings, resumes, resumes, VOCABULARY,
			AtsFormatChecksTest.CHECKS, FACTS);

	@Test
	void match() {
		UUID posting = postings.add("We need Java, Kafka and Redis.");
		String hash = resumes.add("Java 17, Spring Boot, Redis");

		AtsPostingMatch match = service.scan(posting, null);

		assertThat(match.state()).isEqualTo(AtsMatchState.SCANNED);
		assertThat(match.resumeHash()).isEqualTo(hash);
		assertThat(match.score()).isEqualTo(71);
		assertThat(match.pass()).as("Needs work").isFalse();
		assertThat(match.passMark()).isEqualTo(80);
		assertThat(match.keywords()).containsExactly(new AtsKeywordView("Java", 3, true),
				new AtsKeywordView("Apache Kafka", 2, false), new AtsKeywordView("Redis", 2, true));
	}

	@Test
	void alias() {
		UUID posting = postings.add("Experience with SpringBoot.");
		resumes.add("Five years on the Spring framework.");

		assertThat(service.scan(posting, null).keywords()).containsExactly(new AtsKeywordView("Spring Boot", 3, true));
	}

	@Test
	void wholeTerm() {
		UUID posting = postings.add("Reactive services in Java.");
		resumes.add("Java");

		assertThat(service.scan(posting, null).keywords()).extracting(AtsKeywordView::term).containsExactly("Java");
	}

	@Test
	void pass() {
		UUID posting = postings.add("Java and Kafka.");
		resumes.add("Core Java; Apache Kafka");

		AtsPostingMatch match = service.scan(posting, null);

		assertThat(match.score()).isEqualTo(100);
		assertThat(match.pass()).isTrue();
		assertThat(match.keywords()).allMatch(AtsKeywordView::found);
	}

	@Test
	void noKnownKeywords() {
		UUID posting = postings.add("We are hiring a pastry chef.");
		String hash = resumes.add("Java");

		assertThat(service.scan(posting, null))
			.isEqualTo(new AtsPostingMatch(AtsMatchState.NO_KNOWN_KEYWORDS, hash, null, 80, null, List.of(), List.of(),
					Tailoring.NONE));
	}

	@Test
	void preliminary() {
		UUID posting = postings.add(null);
		UUID blank = postings.add("  ");
		String hash = resumes.add("Java");

		assertThat(service.scan(posting, null))
			.isEqualTo(new AtsPostingMatch(AtsMatchState.NO_DESCRIPTION, hash, null, 80, null, List.of(), List.of(),
					Tailoring.NONE));
		assertThat(service.scan(blank, null).state()).isEqualTo(AtsMatchState.NO_DESCRIPTION);
	}

	@Test
	void noResume() {
		UUID posting = postings.add("Java");

		assertThat(service.scan(posting, null))
			.isEqualTo(new AtsPostingMatch(AtsMatchState.NO_RESUME, null, null, 80, null, List.of(), List.of(),
					Tailoring.NONE));
	}

	@Test
	void imagePdf() {
		UUID posting = postings.add("Java");
		String hash = resumes.add(" \n\f 12 ");

		assertThat(service.scan(posting, null))
			.isEqualTo(new AtsPostingMatch(AtsMatchState.NO_RESUME_TEXT, hash, null, 80, null, List.of(), List.of(),
					Tailoring.NONE));
	}

	@Test
	void pickVersion() {
		UUID posting = postings.add("Java and Kafka");
		String older = resumes.add("Java, Kafka");
		String latest = resumes.add("Java");

		assertThat(service.scan(posting, null).resumeHash()).isEqualTo(latest);
		assertThat(service.scan(posting, null).score()).isEqualTo(60);
		AtsPostingMatch picked = service.scan(posting, older);
		assertThat(picked.resumeHash()).isEqualTo(older);
		assertThat(picked.score()).isEqualTo(100);
		assertThat(service.scan(posting, "").resumeHash()).as("blank reads as absent").isEqualTo(latest);
	}

	@Test
	void unknownHashOrPostingIsNotFound() {
		UUID posting = postings.add("Java");
		resumes.add("Java");

		assertThatThrownBy(() -> service.scan(posting, "f".repeat(64)))
			.isInstanceOf(AtsScanService.NotFoundException.class)
			.hasMessageContaining("No resume version");
		assertThatThrownBy(() -> service.scan(posting, "not-a-hash"))
			.isInstanceOf(AtsScanService.NotFoundException.class);
		assertThatThrownBy(() -> service.scan(UUID.randomUUID(), null))
			.isInstanceOf(AtsScanService.NotFoundException.class)
			.hasMessageContaining("No posting");
	}

	@Test
	void theSameInputsGiveTheSameResult() {
		UUID posting = postings.add("Java, Kafka, Redis");
		resumes.add("Java, Redis");

		assertThat(service.scan(posting, null)).isEqualTo(service.scan(posting, null));
	}

	// Story 19: the ATS scanner, on a pasted description.

	/** {@link AtsFormatChecksTest#GOOD} with these skills: every format check passes. */
	private static String resume(String skills) {
		return AtsFormatChecksTest.GOOD.replace("Java, Spring Boot", skills);
	}

	@Test
	void scannerFullPass() {
		String hash = resumes.add(resume("Java, Apache Kafka, Redis"));

		AtsDescriptionScan scan = service.scanDescription("Java, Kafka and Redis.", null);

		assertThat(scan.state()).isEqualTo(AtsMatchState.SCANNED);
		assertThat(scan.resumeHash()).isEqualTo(hash);
		assertThat(scan.score()).isEqualTo(100);
		assertThat(scan.pass()).isTrue();
		assertThat(scan.checks()).hasSize(5).allMatch(AtsFormatCheckView::pass);
		assertThat(scan.verdict()).isEqualTo(AtsVerdict.PASS);
	}

	@Test
	void scannerKeywordsPassButACheckFails() {
		// Java 3, Kafka 2, Redis 2, Spring Boot 3, CI/CD 2 mentioned; all but CI/CD found: 10 of 12, 83%.
		resumes.add(resume("Java, Kafka, Redis, Spring Boot").replace("+91 98765 43210", ""));

		AtsDescriptionScan scan = service.scanDescription("Java, Kafka, Redis, Spring Boot, CI/CD", null);

		assertThat(scan.score()).isEqualTo(83);
		assertThat(scan.pass()).as("keywords alone pass").isTrue();
		assertThat(checks(scan)).containsEntry(AtsFormatCheck.PHONE, false);
		assertThat(scan.verdict()).isEqualTo(AtsVerdict.NEEDS_WORK);
	}

	@Test
	void scannerKeywordsBelowThePassMarkNeedWork() {
		resumes.add(resume("Java"));

		AtsDescriptionScan scan = service.scanDescription("Java, Kafka and Redis.", null);

		assertThat(scan.score()).isEqualTo(43);
		assertThat(scan.checks()).allMatch(AtsFormatCheckView::pass);
		assertThat(scan.verdict()).isEqualTo(AtsVerdict.NEEDS_WORK);
		assertThat(scan.keywords()).containsExactly(new AtsKeywordView("Java", 3, true),
				new AtsKeywordView("Apache Kafka", 2, false), new AtsKeywordView("Redis", 2, false));
	}

	@Test
	void scannerHeadings() {
		resumes.add(resume("Java").replace("PROFESSIONAL EXPERIENCE", "Experience:").replace("EDUCATION", "B.Tech"));

		AtsDescriptionScan scan = service.scanDescription("Java", null);

		assertThat(scan.score()).isEqualTo(100);
		assertThat(scan.checks().get(0).check()).isEqualTo(AtsFormatCheck.HEADINGS);
		assertThat(scan.checks().get(0).pass()).isFalse();
		assertThat(scan.checks().get(0).missing()).containsExactly("Education");
		assertThat(scan.verdict()).isEqualTo(AtsVerdict.NEEDS_WORK);
	}

	@Test
	void scannerPassesTheUsersOwnHeadings() {
		resumes.add(AtsFormatChecksTest.USERS.replace("Java, Spring Boot", "Java"));

		AtsDescriptionScan scan = service.scanDescription("Java", null);

		assertThat(scan.checks()).hasSize(5).allMatch(AtsFormatCheckView::pass);
		assertThat(scan.verdict()).isEqualTo(AtsVerdict.PASS);
	}

	@Test
	void scannerHeaderOnly() {
		resumes.add("""
				ASHA MENON
				asha.menon@example.com
				+91 98765 43210
				SUMMARY
				SKILLS
				Java
				PROFESSIONAL EXPERIENCE
				EDUCATION
				line 9
				Java Developer, Kochi
				""");

		AtsDescriptionScan scan = service.scanDescription("Java", null);

		assertThat(checks(scan)).containsEntry(AtsFormatCheck.TITLE_IN_HEADER, false)
			.containsEntry(AtsFormatCheck.CITY_IN_HEADER, false)
			.containsEntry(AtsFormatCheck.HEADINGS, true)
			.containsEntry(AtsFormatCheck.EMAIL, true)
			.containsEntry(AtsFormatCheck.PHONE, true);
		assertThat(scan.verdict()).isEqualTo(AtsVerdict.NEEDS_WORK);
	}

	@Test
	void scannerNoKnownKeywordsStillChecksTheFormatButGivesNoVerdict() {
		String hash = resumes.add(resume("Java"));

		AtsDescriptionScan scan = service.scanDescription("We are hiring a pastry chef.", null);

		assertThat(scan.state()).isEqualTo(AtsMatchState.NO_KNOWN_KEYWORDS);
		assertThat(scan.resumeHash()).isEqualTo(hash);
		assertThat(scan.score()).isNull();
		assertThat(scan.pass()).isNull();
		assertThat(scan.keywords()).isEmpty();
		assertThat(scan.checks()).hasSize(5).allMatch(AtsFormatCheckView::pass);
		assertThat(scan.verdict()).isNull();
	}

	@Test
	void scannerImagePdfHasNoChecks() {
		String hash = resumes.add(" \n\f 12 ");

		assertThat(service.scanDescription("Java", null))
			.isEqualTo(new AtsDescriptionScan(AtsMatchState.NO_RESUME_TEXT, hash, null, 80, null, List.of(), List.of(),
					Tailoring.NONE, List.of(), null));
		assertThat(service.scanDescription("a pastry chef", null).state()).as("before the keyword check")
			.isEqualTo(AtsMatchState.NO_RESUME_TEXT);
	}

	@Test
	void scannerNoResume() {
		assertThat(service.scanDescription("Java", null))
			.isEqualTo(new AtsDescriptionScan(AtsMatchState.NO_RESUME, null, null, 80, null, List.of(), List.of(),
					Tailoring.NONE, List.of(), null));
	}

	@Test
	void scannerBlankDescriptionIsRefused() {
		resumes.add(resume("Java"));

		for (String blank : new String[] { null, "", "   \n\t " }) {
			assertThatThrownBy(() -> service.scanDescription(blank, null))
				.isInstanceOf(AtsScanService.InvalidScanRequestException.class)
				.hasMessage("Paste a job description to scan.");
		}
	}

	@Test
	void scannerTooLongDescriptionIsRefusedNamingTheLimit() {
		resumes.add(resume("Java"));

		assertThatThrownBy(() -> service.scanDescription("J".repeat(50_001), null))
			.isInstanceOf(AtsScanService.InvalidScanRequestException.class)
			.hasMessage("The description is longer than 50,000 characters; shorten it to scan.");
		assertThat(service.scanDescription("Java " + "x".repeat(49_995), null).state()).as("50,000 is taken")
			.isEqualTo(AtsMatchState.SCANNED);
	}

	@Test
	void scannerPicksAVersionAndAnUnknownOneIsNotFound() {
		String older = resumes.add(resume("Java, Kafka"));
		String latest = resumes.add(resume("Java"));

		assertThat(service.scanDescription("Java and Kafka", null).resumeHash()).isEqualTo(latest);
		AtsDescriptionScan picked = service.scanDescription("Java and Kafka", older);
		assertThat(picked.resumeHash()).isEqualTo(older);
		assertThat(picked.score()).isEqualTo(100);
		assertThatThrownBy(() -> service.scanDescription("Java", "f".repeat(64)))
			.isInstanceOf(AtsScanService.NotFoundException.class)
			.hasMessageContaining("No resume version");
		for (String malformed : new String[] { "F".repeat(64), "f".repeat(63), "CONFIDENTIAL-JD Java" }) {
			assertThatThrownBy(() -> service.scanDescription("Java", malformed))
				.isInstanceOf(AtsScanService.InvalidScanRequestException.class)
				.hasMessage("The resume version must be a SHA-256 in lower-case hex.");
		}
	}

	@Test
	void scannerMatchesThePostingScanOnTheSameText() {
		String description = "Java, Kafka, Redis, SpringBoot; reactive streams.";
		UUID posting = postings.add(description);
		resumes.add(resume("Java, Redis, Spring framework"));

		AtsPostingMatch match = service.scan(posting, null);
		AtsDescriptionScan scan = service.scanDescription(description, null);

		assertThat(scan.score()).isEqualTo(match.score());
		assertThat(scan.pass()).isEqualTo(match.pass());
		assertThat(scan.keywords()).isEqualTo(match.keywords());
		assertThat(scan.skillGaps()).isEqualTo(match.skillGaps());
		assertThat(service.scanDescription(description, null)).as("deterministic").isEqualTo(scan);
	}

	@Test
	void anInvalidDescriptionsMessageNeverQuotesIt() {
		resumes.add(resume("Java"));
		String secret = "CONFIDENTIAL-JD-" + "z".repeat(50_000);

		assertThatThrownBy(() -> service.scanDescription(secret, null)).message().doesNotContain("CONFIDENTIAL");
		assertThat(new AtsScanRequest(secret, null).toString()).doesNotContain("CONFIDENTIAL").contains("50016");
	}

	// Story 24: skill gaps beyond the ATS vocabulary.

	@Test
	void skillGapsSitBesideTheMatchWithoutChangingTheScore() {
		UUID posting = postings.add("Java and Kafka on Terraform; Golang, Terraform modules; Docker.");
		resumes.add("Java 17, Docker");

		AtsPostingMatch match = service.scan(posting, null);

		assertThat(match.state()).isEqualTo(AtsMatchState.SCANNED);
		assertThat(match.score()).as("Java 3 found, Kafka 2 missing, as before").isEqualTo(60);
		assertThat(match.keywords()).extracting(AtsKeywordView::term).containsExactly("Java", "Apache Kafka");
		assertThat(match.skillGaps()).as("most mentions first; Docker is in the resume; Kafka is in the vocabulary")
			.containsExactly("Terraform", "Golang");
	}

	@Test
	void skillGapsAreGivenWhenNoKnownKeywordIsMentioned() {
		UUID posting = postings.add("Golang and Rust services on Terraform. Golang first.");
		String hash = resumes.add("Python");

		assertThat(service.scan(posting, null)).isEqualTo(new AtsPostingMatch(AtsMatchState.NO_KNOWN_KEYWORDS, hash,
				null, 80, null, List.of(), List.of("Golang", "Rust", "Terraform"),
				new Tailoring(List.of(new Addition("Golang", Source.SKILL, "languages", "Services in Golang and Java.",
						"Golang", Placement.SKILLS)),
						List.of(new Gap("Rust", Source.SKILL), new Gap("Terraform", Source.SKILL)), List.of())));
	}

	@Test
	void noSkillGapsWithoutADescriptionAResumeOrReadableText() {
		UUID preliminary = postings.add(null);
		UUID posting = postings.add("Golang and Terraform.");
		UUID withKeywords = postings.add("Java, Golang and Terraform.");

		assertThat(service.scan(posting, null).skillGaps()).as("no resume").isEmpty();
		resumes.add(" \n\f 12 ");
		assertThat(service.scan(posting, null)).as("no readable text: state as before")
			.isEqualTo(new AtsPostingMatch(AtsMatchState.NO_KNOWN_KEYWORDS, resumes.latestHash(), null, 80, null,
					List.of(), List.of(), Tailoring.NONE));
		assertThat(service.scan(withKeywords, null).state()).isEqualTo(AtsMatchState.NO_RESUME_TEXT);
		assertThat(service.scan(withKeywords, null).skillGaps()).isEmpty();
		resumes.add("Java");
		assertThat(service.scan(preliminary, null).skillGaps()).as("no description").isEmpty();
	}

	@Test
	void anUnavailableResumeTextGivesNoSkillGapsAndTheSameAnswerAsBefore() {
		UUID posting = postings.add("Golang and Terraform.");
		String hash = resumes.addUnavailable();

		assertThat(service.scan(posting, null)).isEqualTo(new AtsPostingMatch(AtsMatchState.NO_KNOWN_KEYWORDS, hash,
				null, 80, null, List.of(), List.of(), Tailoring.NONE));
	}

	@Test
	void theLongerNameAndOtherSpellingsShowOnThePostingScan() {
		UUID posting = postings.add("Java with React Native and Postgres.");
		resumes.add("Java");

		AtsPostingMatch match = service.scan(posting, null);

		assertThat(match.keywords()).extracting(AtsKeywordView::term).containsExactly("Java", "React");
		assertThat(match.skillGaps()).containsExactly("PostgreSQL", "React Native");
	}

	@Test
	void theScannerGivesTheSameSkillGapsAsThePostingScan() {
		String description = "Java and Kafka on Terraform; Golang, Terraform modules.";
		UUID posting = postings.add(description);
		resumes.add(resume("Java"));

		AtsDescriptionScan scan = service.scanDescription(description, null);

		assertThat(scan.skillGaps()).containsExactly("Terraform", "Golang").isEqualTo(service.scan(posting, null).skillGaps());
		assertThat(scan.score()).isEqualTo(60);
	}

	@Test
	void theScannerGivesSkillGapsWithNoKnownKeywords() {
		resumes.add(resume("Java"));

		AtsDescriptionScan scan = service.scanDescription("A Golang role with Terraform.", null);

		assertThat(scan.state()).isEqualTo(AtsMatchState.NO_KNOWN_KEYWORDS);
		assertThat(scan.score()).isNull();
		assertThat(scan.skillGaps()).containsExactly("Golang", "Terraform");
		assertThat(scan.checks()).hasSize(5);
	}

	@Test
	void theScannerGivesNoSkillGapsWithoutReadableText() {
		resumes.add(" \n\f 12 ");

		assertThat(service.scanDescription("A Golang role with Terraform.", null).skillGaps()).isEmpty();
	}

	// Story 25: tailoring suggestions.

	@Test
	void tailoringSitsBesideTheMatchWithoutChangingIt() {
		UUID posting = postings.add("Java, Kafka, Redis and React; Terraform and Golang.");
		resumes.add("Java 17, React");

		AtsPostingMatch match = service.scan(posting, null);

		assertThat(match.score()).as("Java 3 and React 1 of 8, as without tailoring").isEqualTo(50);
		assertThat(match.keywords()).extracting(AtsKeywordView::term)
			.containsExactly("Java", "Apache Kafka", "Redis", "React");
		assertThat(match.skillGaps()).containsExactly("Golang", "Terraform");
		assertThat(match.tailoring()).isEqualTo(new Tailoring(
				List.of(new Addition("Apache Kafka", Source.KEYWORD, "events",
						"Built event pipelines with Apache Kafka for order tracking.", "Apache Kafka",
						Placement.SKILLS_AND_EXPERIENCE),
						new Addition("Redis", Source.KEYWORD, "databases", "PostgreSQL, MySQL and Redis.", "Redis",
								Placement.SKILLS),
						new Addition("Golang", Source.SKILL, "languages", "Services in Golang and Java.", "Golang",
								Placement.SKILLS)),
				List.of(new Gap("Terraform", Source.SKILL)), List.of("Java", "React")));
	}

	@Test
	void theScannerGivesTheSameTailoringAsThePostingScan() {
		String description = "Java, Kafka, Redis and React; Terraform and Golang.";
		UUID posting = postings.add(description);
		resumes.add(resume("Java 17, React"));

		AtsDescriptionScan scan = service.scanDescription(description, null);

		assertThat(scan.tailoring()).isEqualTo(service.scan(posting, null).tailoring());
		assertThat(scan.tailoring().add()).extracting(Addition::term).containsExactly("Apache Kafka", "Redis", "Golang");
		assertThat(scan.tailoring().gaps()).containsExactly(new Gap("Terraform", Source.SKILL));
	}

	@Test
	void theScannerGivesTailoringWithNoKnownKeywordsButNothingToLeadWith() {
		resumes.add(resume("Python"));

		AtsDescriptionScan scan = service.scanDescription("A Golang role with Terraform.", null);

		assertThat(scan.state()).isEqualTo(AtsMatchState.NO_KNOWN_KEYWORDS);
		assertThat(scan.tailoring().add()).extracting(Addition::term).containsExactly("Golang");
		assertThat(scan.tailoring().gaps()).containsExactly(new Gap("Terraform", Source.SKILL));
		assertThat(scan.tailoring().leadWith()).isEmpty();
	}

	@Test
	void noTailoringWhenUnscored() {
		UUID preliminary = postings.add(null);
		UUID posting = postings.add("Java, Kafka and Golang.");

		assertThat(service.scan(posting, null).tailoring()).as("no resume").isEqualTo(Tailoring.NONE);
		assertThat(service.scanDescription("Java, Kafka and Golang.", null).tailoring()).isEqualTo(Tailoring.NONE);
		resumes.add(" \n\f 12 ");
		assertThat(service.scan(posting, null).tailoring()).as("no readable text").isEqualTo(Tailoring.NONE);
		assertThat(service.scanDescription("Java, Kafka and Golang.", null).tailoring()).isEqualTo(Tailoring.NONE);
		resumes.add("Java");
		assertThat(service.scan(preliminary, null).tailoring()).as("no description").isEqualTo(Tailoring.NONE);
	}

	private static Map<AtsFormatCheck, Boolean> checks(AtsDescriptionScan scan) {
		Map<AtsFormatCheck, Boolean> pass = new HashMap<>();
		scan.checks().forEach(check -> pass.put(check.check(), check.pass()));
		return pass;
	}

	/** Postings by id, each with its description; only {@code find} is used. */
	private static final class Postings implements PostingQueries {

		private final Map<UUID, PostingDetail> byId = new HashMap<>();

		UUID add(String description) {
			UUID id = UUID.randomUUID();
			byId.put(id, new PostingDetail(new PostingView(id, null, null, "Java Developer", "Acme", "Kochi",
					WorkMode.HYBRID, null, null, Instant.EPOCH, Stage.SCORED, null, null), description));
			return id;
		}

		@Override
		public Optional<PostingDetail> find(UUID postingId) {
			return Optional.ofNullable(byId.get(postingId));
		}

		@Override
		public List<PostingView> firstSeenSince(Collection<Stage> stages, Instant since) {
			throw new UnsupportedOperationException();
		}

		@Override
		public List<PostingView> restoredAwaitingScoreFirstSeenSince(Instant since) {
			throw new UnsupportedOperationException();
		}

		@Override
		public List<PostingView> droppedFirstSeenSince(DropReason reason, Instant since) {
			throw new UnsupportedOperationException();
		}

		@Override
		public PostingPage search(PostingSearch search, int limit) {
			throw new UnsupportedOperationException();
		}

		@Override
		public List<String> creditedSourceNames() {
			throw new UnsupportedOperationException();
		}

		@Override
		public Set<String> creditNamesOf(String runSourceName) {
			throw new UnsupportedOperationException();
		}

		@Override
		public Optional<UUID> findByDedupeKey(String company, String title, String location) {
			throw new UnsupportedOperationException();
		}

		@Override
		public Optional<Stage> stageOf(UUID postingId) {
			throw new UnsupportedOperationException();
		}

		@Override
		public Map<UUID, List<PostingCredit>> credits(Collection<UUID> postingIds) {
			throw new UnsupportedOperationException();
		}

	}

	/** Resume versions, the last added the latest, each with the text its PDF yields. */
	private static final class Resumes implements ResumeVersions, ResumeTexts {

		private final Map<String, String> textByHash = new LinkedHashMap<>();

		/** Versions whose stored file is missing or altered. */
		private final Set<String> unavailable = new HashSet<>();

		String add(String text) {
			String hash = String.format("%064x", textByHash.size() + 1);
			textByHash.put(hash, text);
			return hash;
		}

		@Override
		public Optional<ResumeVersion> find(String hash) {
			return textByHash.containsKey(hash)
					? Optional.of(new ResumeVersion(hash, "v", "resume.pdf", 1, Instant.EPOCH)) : Optional.empty();
		}

		/** A version whose stored file has gone missing. */
		String addUnavailable() {
			String hash = add("never read");
			unavailable.add(hash);
			return hash;
		}

		String latestHash() {
			return latest().orElseThrow().hash();
		}

		@Override
		public Optional<ResumeVersion> latest() {
			return textByHash.keySet().stream().reduce((first, second) -> second).flatMap(this::find);
		}

		@Override
		public List<ResumeVersion> list() {
			throw new UnsupportedOperationException();
		}

		@Override
		public Optional<String> text(String hash) {
			if (unavailable.contains(hash)) {
				throw new ResumeTextUnavailableException("missing", null);
			}
			return Optional.ofNullable(textByHash.get(hash));
		}

	}

}
