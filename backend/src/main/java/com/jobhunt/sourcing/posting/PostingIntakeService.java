package com.jobhunt.sourcing.posting;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import com.jobhunt.sourcing.AttachOutcome;
import com.jobhunt.sourcing.DateSemantic;
import com.jobhunt.sourcing.IntakeOutcome;
import com.jobhunt.sourcing.IntakeResult;
import com.jobhunt.sourcing.PastedPosting;
import com.jobhunt.sourcing.PastedPostingConflictException;
import com.jobhunt.sourcing.PastedPostingRejectedException;
import com.jobhunt.sourcing.PostingIntake;
import com.jobhunt.sourcing.PostingStages;
import com.jobhunt.sourcing.Stage;
import com.jobhunt.sourcing.WorkMode;
import com.jobhunt.sourcing.source.NormalizedPosting;
import com.jobhunt.sourcing.watchlist.WatchListService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@link PostingIntake}: checks and normalizes the pasted fields, builds a {@code paste} {@link NormalizedPosting},
 * then stores it through {@link PostingStore} in one transaction, as collection stores a source's posting, except
 * that a new one is always {@code NEW} (paste is exempt from AD-4: no eligibility rule, no baseline). Makes no
 * outbound request.
 * <p>
 * A paste with no URL is the only kind of posting stored with no {@code url} and {@code apply_url}: its first source
 * row is the paste's, with no {@code source_url}. A posting's links never change, so one credited later by another
 * source still has none.
 * <p>
 * Two identical pastes at once: the second one's insert breaks the {@code (source_name, external_id)} unique key
 * (SQLState {@value #UNIQUE_VIOLATION}), and it is retried once, then finding the first one
 * ({@link IntakeOutcome#ALREADY_SEEN}); a second unique violation is a {@link PastedPostingConflictException}. Any other
 * integrity violation is not retried.
 * <p>
 * Once stored, the paste is shown to the watch list ({@link WatchListService#notice}): a link on a known ATS board adds
 * that board, and a company with none is queued for the name-guess probe (CAP-12). That runs after the intake's
 * transaction, and its failure never fails the paste.
 */
@Service
class PostingIntakeService implements PostingIntake {

	/** Postgres' SQLState for a unique-key violation. */
	static final String UNIQUE_VIOLATION = "23505";

	private static final Logger log = LoggerFactory.getLogger(PostingIntakeService.class);

	private final PostingStore store;

	private final PostingRepository postings;

	private final PostingStages stages;

	private final Clock clock;

	private final WatchListService watchList;

	private final TransactionTemplate tx;

	PostingIntakeService(PostingStore store, PostingRepository postings, PostingStages stages, Clock clock,
			WatchListService watchList, PlatformTransactionManager transactionManager) {
		this.store = store;
		this.postings = postings;
		this.stages = stages;
		this.clock = clock;
		this.watchList = watchList;
		this.tx = new TransactionTemplate(transactionManager);
	}

	@Override
	public IntakeResult intake(PastedPosting pasted) {
		Objects.requireNonNull(pasted, "pasted");
		NormalizedPosting posting = normalize(pasted);
		IntakeResult result;
		try {
			result = tx.execute(status -> store(posting));
		}
		catch (DataIntegrityViolationException ex) {
			if (!uniqueViolation(ex)) {
				throw ex;
			}
			log.info("A paste of the same job was stored meanwhile; reading it");
			try {
				result = tx.execute(status -> store(posting));
			}
			catch (DataIntegrityViolationException again) {
				if (!uniqueViolation(again)) {
					throw again;
				}
				throw new PastedPostingConflictException("The same job was being added at the same time. Try again.",
						again);
			}
		}
		log.info("Pasted {} at {}: {} posting {} ({})", posting.title(), posting.company(), result.outcome(),
				result.postingId(), result.stage());
		noticeOnWatchList(posting);
		return result;
	}

	/** Shows the stored paste to the watch list; a failure is logged and never fails the paste. */
	private void noticeOnWatchList(NormalizedPosting posting) {
		try {
			watchList.notice(posting);
		}
		catch (RuntimeException ex) {
			log.warn("The watch list could not take note of the paste from {}", posting.company(), ex);
		}
	}

	@Override
	public AttachOutcome attachDescription(UUID postingId, String description) {
		Objects.requireNonNull(postingId, "postingId");
		String text = description(description);
		if (stages.attachFullDescriptionIfPreliminary(postingId, text)) {
			return AttachOutcome.ATTACHED;
		}
		return postings.findById(postingId)
			.map(found -> found.description() != null ? AttachOutcome.HAS_DESCRIPTION : AttachOutcome.NOT_PRELIMINARY)
			.orElse(AttachOutcome.NOT_FOUND);
	}

	private IntakeResult store(NormalizedPosting posting) {
		Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
		Optional<UUID> pastedBefore = store.postingOf(posting.sourceName(), posting.externalId());
		if (pastedBefore.isPresent()) {
			UUID id = pastedBefore.get();
			Posting found = postings.findById(id).orElseThrow();
			boolean attached = found.description() == null
					&& stages.attachFullDescription(id, posting.description());
			return result(IntakeOutcome.ALREADY_SEEN, id, attached);
		}
		Optional<Posting> canonical = store.canonicalFor(posting, now);
		if (canonical.isPresent()) {
			Posting found = canonical.get();
			boolean dropped = found.stage() == Stage.DROPPED;
			boolean attached = store.credit(found, posting, now);
			if (dropped) {
				return result(IntakeOutcome.SEEN_EARLIER, found.id(), false);
			}
			IntakeResult credited = result(IntakeOutcome.ALREADY_LISTED, found.id(), attached);
			return credited.runNeeded() ? result(IntakeOutcome.UPDATED, found.id(), true) : credited;
		}
		Posting stored = store.insert(posting, now, true);
		store.flush();
		return result(IntakeOutcome.CREATED, stored.id(), true);
	}

	/** The answer, with the posting's stage now; a Run is needed only when this request left it {@code NEW}. */
	private IntakeResult result(IntakeOutcome outcome, UUID postingId, boolean changed) {
		Posting now = postings.findById(postingId).orElseThrow();
		return new IntakeResult(outcome, postingId, now.stage(), now.dropReason(), changed && now.stage() == Stage.NEW);
	}

	/** The pasted fields checked and normalized, as a {@code paste} posting. */
	static NormalizedPosting normalize(PastedPosting pasted) {
		String url = PastedUrl.checked(pasted.url());
		String title = required(pasted.title(), "title");
		String company = required(pasted.company(), "company");
		String location = optional(pasted.location(), "location", MAX_FIELD);
		String salary = optional(pasted.salaryText(), "salary text", MAX_SALARY);
		String description = description(pasted.description());
		// With no URL, company and title join the text: two roles sharing a recruiter's description stay apart.
		String externalId = sha256(url != null ? PastedUrl.normalized(url)
				: Normalization.company(company) + "\n" + Normalization.title(title) + "\n"
						+ PastedText.identity(description));
		WorkMode workMode = pasted.workMode() == null ? WorkMode.UNKNOWN : pasted.workMode();
		return new NormalizedPosting(NormalizedPosting.PASTE, externalId, url, url, company, title, workMode, location,
				List.of(), null, DateSemantic.PUBLISHED, description, salary, List.of());
	}

	/** A pasted description as stored: plain text. */
	private static String description(String pasted) {
		String text = PastedText.description(pasted);
		if (text == null) {
			throw new PastedPostingRejectedException("The description is required.");
		}
		// Judged as stored: after HTML tags are stripped and spacing normalized.
		if (text.length() > MAX_DESCRIPTION) {
			throw new PastedPostingRejectedException(
					"The description is longer than " + MAX_DESCRIPTION + " characters.");
		}
		return text;
	}

	private static String required(String value, String name) {
		String text = optional(value, name, MAX_FIELD);
		if (text == null) {
			throw new PastedPostingRejectedException("The " + name + " is required.");
		}
		return text;
	}

	private static String optional(String value, String name, int max) {
		String text = PastedText.field(value);
		if (text != null && text.length() > max) {
			throw new PastedPostingRejectedException("The " + name + " is longer than " + max + " characters.");
		}
		return text;
	}

	/** Whether the violation, or anything that caused it, is a unique-key violation. */
	private static boolean uniqueViolation(Throwable ex) {
		for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
			if (cause instanceof SQLException sql && UNIQUE_VIOLATION.equals(sql.getSQLState())) {
				return true;
			}
		}
		return false;
	}

	static String sha256(String text) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest);
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 is unavailable", ex);
		}
	}

}
