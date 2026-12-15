package com.jobhunt.ats.scan;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import com.jobhunt.ats.scan.AtsVocabulary.Coverage;
import com.jobhunt.profile.CandidateProfile;
import com.jobhunt.profile.CandidateProfile.AtsKeyword;
import com.jobhunt.profile.CandidateProfile.Fact;
import com.jobhunt.resumes.ResumeTextUnavailableException;
import com.jobhunt.resumes.ResumeTexts;
import com.jobhunt.resumes.ResumeVersion;
import com.jobhunt.resumes.ResumeVersions;
import com.jobhunt.sourcing.PostingDetail;
import com.jobhunt.sourcing.PostingIntake;
import com.jobhunt.sourcing.PostingQueries;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Scans a description, a posting's or one the user pasted, against one resume version's extracted text (CAP-18),
 * lists the dictionary skills it names that the resume lacks beyond the ATS vocabulary (CAP-20,
 * {@link SkillDictionary}) and suggests how to tailor the resume from the profile's facts (CAP-21, {@link Tailoring}).
 * Read-only: nothing is stored, and the same description, resume and profile always give the same result. A pasted
 * description is never stored, logged or put in an exception message.
 */
@Service
class AtsScanService {

	private static final Logger log = LoggerFactory.getLogger(AtsScanService.class);

	/** A resume version's name: its SHA-256, in lower-case hex. */
	private static final Pattern HASH = Pattern.compile("[0-9a-f]{64}");

	private final PostingQueries postings;

	private final ResumeVersions versions;

	private final ResumeTexts texts;

	private final AtsVocabulary vocabulary;

	private final AtsFormatChecks formatChecks;

	private final List<Fact> facts;

	@Autowired
	AtsScanService(PostingQueries postings, ResumeVersions versions, ResumeTexts texts, AtsVocabulary vocabulary,
			AtsFormatChecks formatChecks, CandidateProfile profile) {
		this(postings, versions, texts, vocabulary, formatChecks, profile.facts());
	}

	/** @param facts the profile's facts, in profile order, that back tailoring suggestions (CAP-21) */
	AtsScanService(PostingQueries postings, ResumeVersions versions, ResumeTexts texts, AtsVocabulary vocabulary,
			AtsFormatChecks formatChecks, List<Fact> facts) {
		this.postings = postings;
		this.versions = versions;
		this.texts = texts;
		this.vocabulary = vocabulary;
		this.formatChecks = formatChecks;
		this.facts = List.copyOf(facts);
	}

	/**
	 * @param resumeHash the version to scan; {@code null} or blank for the latest
	 * @throws NotFoundException when there is no such posting, or no version with {@code resumeHash}
	 */
	AtsPostingMatch scan(UUID postingId, String resumeHash) {
		PostingDetail posting = postings.find(postingId)
			.orElseThrow(() -> new NotFoundException("No posting with id " + postingId + "."));
		String hash = version(resumeHash).map(ResumeVersion::hash).orElse(null);
		String description = posting.description();
		if (description == null || description.isBlank()) {
			return AtsPostingMatch.unscored(AtsMatchState.NO_DESCRIPTION, hash);
		}
		if (hash == null) {
			return AtsPostingMatch.unscored(AtsMatchState.NO_RESUME, null);
		}
		List<AtsKeyword> mentioned = vocabulary.mentionedIn(description);
		if (mentioned.isEmpty()) {
			List<String> gaps = gapsIfReadable(description, hash);
			return AtsPostingMatch.unscored(AtsMatchState.NO_KNOWN_KEYWORDS, hash, gaps, tailoring(null, gaps));
		}
		String text = text(hash);
		if (!readable(text)) {
			return AtsPostingMatch.unscored(AtsMatchState.NO_RESUME_TEXT, hash);
		}
		Coverage coverage = vocabulary.coverage(mentioned, text);
		List<String> gaps = SkillDictionary.gaps(description, text, vocabulary);
		return new AtsPostingMatch(AtsMatchState.SCANNED, hash, coverage.score(), AtsVocabulary.PASS_MARK,
				coverage.pass(), views(coverage), gaps, tailoring(coverage, gaps));
	}

	/**
	 * Scans a pasted description: story 18's keyword match plus the lens's five format checks and its verdict. The
	 * format checks need only the resume, so they are given even when the description names no known keyword; a
	 * resume with no readable text gets neither.
	 * @param resumeHash the version to scan; {@code null} or blank for the latest
	 * @throws InvalidScanRequestException when the description is blank or over
	 * {@value PostingIntake#MAX_DESCRIPTION} characters, or {@code resumeHash} is not a SHA-256 in lower-case hex
	 * @throws NotFoundException when there is no version with {@code resumeHash}
	 */
	AtsDescriptionScan scanDescription(String description, String resumeHash) {
		if (description == null || description.isBlank()) {
			throw new InvalidScanRequestException("Paste a job description to scan.");
		}
		if (description.length() > PostingIntake.MAX_DESCRIPTION) {
			throw new InvalidScanRequestException("The description is longer than "
					+ String.format(Locale.ROOT, "%,d", PostingIntake.MAX_DESCRIPTION) + " characters; shorten it to scan.");
		}
		if (resumeHash != null && !resumeHash.isBlank() && !HASH.matcher(resumeHash).matches()) {
			throw new InvalidScanRequestException("The resume version must be a SHA-256 in lower-case hex.");
		}
		String hash = version(resumeHash).map(ResumeVersion::hash).orElse(null);
		if (hash == null) {
			return AtsDescriptionScan.unscored(AtsMatchState.NO_RESUME, null, List.of());
		}
		String text = text(hash);
		if (!readable(text)) {
			return AtsDescriptionScan.unscored(AtsMatchState.NO_RESUME_TEXT, hash, List.of());
		}
		List<AtsFormatCheckView> checks = formatChecks.check(text);
		List<String> gaps = SkillDictionary.gaps(description, text, vocabulary);
		List<AtsKeyword> mentioned = vocabulary.mentionedIn(description);
		if (mentioned.isEmpty()) {
			return AtsDescriptionScan.unscored(AtsMatchState.NO_KNOWN_KEYWORDS, hash, gaps, tailoring(null, gaps),
					checks);
		}
		Coverage coverage = vocabulary.coverage(mentioned, text);
		AtsVerdict verdict = coverage.pass() && checks.stream().allMatch(AtsFormatCheckView::pass) ? AtsVerdict.PASS
				: AtsVerdict.NEEDS_WORK;
		return new AtsDescriptionScan(AtsMatchState.SCANNED, hash, coverage.score(), AtsVocabulary.PASS_MARK,
				coverage.pass(), views(coverage), gaps, tailoring(coverage, gaps), checks, verdict);
	}

	/** The version asked for, or the latest when none is; empty only when none is uploaded. */
	private Optional<ResumeVersion> version(String resumeHash) {
		return resumeHash == null || resumeHash.isBlank() ? versions.latest()
				: Optional.of(versions.find(resumeHash)
					.orElseThrow(() -> new NotFoundException("No resume version " + resumeHash + ".")));
	}

	/**
	 * The skill gaps for a description that names no known keyword. The state then comes before the resume's text, as
	 * it did before CAP-20: a version whose text is missing, unavailable or unreadable only leaves the gaps out.
	 */
	private List<String> gapsIfReadable(String description, String hash) {
		try {
			return texts.text(hash)
				.filter(AtsScanService::readable)
				.map(text -> SkillDictionary.gaps(description, text, vocabulary))
				.orElse(List.of());
		}
		catch (ResumeTextUnavailableException ex) {
			log.warn("Resume version {} has no readable stored file; skill gaps left out.", hash);
			return List.of();
		}
	}

	/** @param coverage {@code null} when the description mentions no known keyword */
	private Tailoring tailoring(Coverage coverage, List<String> gaps) {
		return Tailoring.of(coverage, gaps, facts, vocabulary);
	}

	private String text(String hash) {
		return texts.text(hash).orElseThrow(() -> new NotFoundException("No resume version " + hash + "."));
	}

	/** Whether an ATS would read anything: the text has at least one letter. */
	private static boolean readable(String text) {
		return text.codePoints().anyMatch(Character::isLetter);
	}

	private static List<AtsKeywordView> views(Coverage coverage) {
		return coverage.keywords()
			.stream()
			.map(result -> new AtsKeywordView(result.keyword().term(), result.keyword().weight(), result.found()))
			.toList();
	}

	/** A scan request with a blank or too long description, or a malformed resume hash. Its message quotes neither. */
	static final class InvalidScanRequestException extends RuntimeException {

		InvalidScanRequestException(String message) {
			super(message);
		}

	}

	/** No such posting or resume version. */
	static final class NotFoundException extends RuntimeException {

		NotFoundException(String message) {
			super(message);
		}

	}

}
