package com.jobhunt.tracking.user;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import com.jobhunt.contacts.Contact;
import com.jobhunt.contacts.ContactActivity;
import com.jobhunt.contacts.ContactQueries;
import com.jobhunt.contacts.PostingContactsView;
import com.jobhunt.contacts.ReferralProgress;
import com.jobhunt.drafting.DraftCompose;
import com.jobhunt.drafting.DraftCompose.Compose;
import com.jobhunt.platform.Ist;
import com.jobhunt.resumes.ResumeVersion;
import com.jobhunt.resumes.ResumeVersions;
import com.jobhunt.sourcing.PostingDetail;
import com.jobhunt.sourcing.PostingQueries;
import com.jobhunt.sourcing.PostingStages;
import com.jobhunt.sourcing.PostingView;
import com.jobhunt.sourcing.Stage;
import com.jobhunt.sourcing.WorkMode;
import com.jobhunt.tracking.ApplicationChannel;
import com.jobhunt.tracking.ApplicationStatus;
import com.jobhunt.tracking.StatusActor;
import com.jobhunt.tracking.store.ApplicationFields;
import com.jobhunt.tracking.store.ApplicationFilter;
import com.jobhunt.tracking.store.ApplicationRow;
import com.jobhunt.tracking.store.ApplicationStore;
import com.jobhunt.tracking.store.DraftSync;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * The user's application writes and the tracker's reads (CAP-7, CAP-15, AD-5): add by hand, mark a posting applied,
 * change status, edit, remove. An application linked to a posting moves the posting to {@code APPLIED} through
 * {@code sourcing}, and its creation and every status change count as contact activity on the posting. The resume
 * version an application was sent with is checked against {@code resumes} (AD-6). "Open in Gmail" on a draft is the
 * single entry point that records an email application (AD-7): it never sends anything, it records the application
 * and returns the compose URL {@code drafting} builds from the posting's current contact. "Mark replied" records a
 * reply (CAP-9), moving an application still waiting for one to Replied.
 */
@Service
class ApplicationService {

	private static final Logger log = LoggerFactory.getLogger(ApplicationService.class);

	/** The note on the Withdrawn row "Undo applied" writes. */
	static final String UNDO_APPLIED = "Undo applied";

	private final ApplicationStore store;

	private final PostingQueries postings;

	private final PostingStages stages;

	private final ContactQueries contacts;

	private final ContactActivity activity;

	private final ResumeVersions resumes;

	private final DraftCompose drafts;

	private final DraftSync draftSync;

	private final Clock clock;

	ApplicationService(ApplicationStore store, PostingQueries postings, PostingStages stages, ContactQueries contacts,
			ContactActivity activity, ResumeVersions resumes, DraftCompose drafts, DraftSync draftSync, Clock clock) {
		this.store = store;
		this.postings = postings;
		this.stages = stages;
		this.contacts = contacts;
		this.activity = activity;
		this.resumes = resumes;
		this.drafts = drafts;
		this.draftSync = draftSync;
		this.clock = clock;
	}

	/**
	 * Adds an application by hand. Without a {@code postingId} it links the posting dedupe would match, if any, when
	 * that posting is qualifying and has no open application; otherwise the application is added unlinked. A posting
	 * is never created. A {@code postingId} given explicitly is always linked (409 when its slot is taken).
	 */
	@Transactional
	TrackerApplicationDetail add(NewApplicationRequest request) {
		LocalDate today = Ist.today(clock);
		ApplicationFields fields;
		try {
			fields = ApplicationInput.fields(request, today, ApplicationChannel.PORTAL, WorkMode.UNKNOWN, today);
		}
		catch (ApplicationInput.InvalidApplicationException ex) {
			throw request.status() == null ? new ApplicationInput.InvalidApplicationException(
					ex.getMessage() + " Status is required.") : ex;
		}
		if (request.status() == null) {
			throw new ApplicationInput.InvalidApplicationException("Status is required.");
		}
		String resumeHash = resumeHash(request.resumeHash());
		UUID postingId = request.postingId();
		if (postingId != null) {
			if (postings.stageOf(postingId).isEmpty()) {
				throw new ApplicationInput.InvalidApplicationException("No posting with id " + postingId + ".");
			}
		}
		else {
			postingId = postings.findByDedupeKey(fields.company(), fields.title(), fields.location())
				.filter(this::linkable)
				.orElse(null);
		}
		return create(postingId, fields, resumeHash, request.status());
	}

	/** An auto-matched posting is linked only while qualifying and with no open application. */
	private boolean linkable(UUID postingId) {
		return postings.stageOf(postingId).map(Stage::qualifying).orElse(false) && !store.hasOpen(postingId);
	}

	/**
	 * "Mark as applied" on a qualifying posting (409 otherwise): an {@code APPLIED} application today, by portal, with
	 * the latest resume version when there is one, prefilled from the posting (company, title, its apply URL, work
	 * mode, location) and its first contact. The prefill keeps to the tracker's own limits, so a later edit of it
	 * passes: text is cut to the field limits, and a link that is too long or not http(s), or a contact email or phone
	 * the tracker would refuse, is left out.
	 */
	@Transactional
	TrackerApplicationDetail markApplied(UUID postingId) {
		Objects.requireNonNull(postingId, "postingId");
		PostingView posting = postings.find(postingId)
			.map(PostingDetail::posting)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No posting with id " + postingId));
		if (!posting.stage().qualifying()) {
			throw new ResponseStatusException(HttpStatus.CONFLICT,
					"Only a qualifying posting can be marked as applied; this one is " + posting.stage() + ".");
		}
		PostingContactsView found = contacts.ofPosting(postingId);
		Contact first = found.contacts().isEmpty() ? null : found.contacts().getFirst();
		ApplicationFields fields = prefill(posting, first, found, ApplicationChannel.PORTAL);
		String resumeHash = resumes.latest().map(ResumeVersion::hash).orElse(null);
		return create(postingId, fields, resumeHash, ApplicationStatus.APPLIED);
	}

	/**
	 * The fields "Mark as applied" and "Open in Gmail" prefill from a posting and one of its contacts: kept to the
	 * tracker's own limits, so a later edit of them passes.
	 */
	private ApplicationFields prefill(PostingView posting, Contact contact, PostingContactsView found,
			ApplicationChannel channel) {
		String jobUrl = ApplicationInput.prefillLink(posting.applyUrl());
		if (jobUrl == null) {
			jobUrl = ApplicationInput.prefillLink(posting.url());
		}
		ApplicationFields fields = new ApplicationFields(
				ApplicationInput.cut(posting.company(), ApplicationInput.MAX_COMPANY),
				ApplicationInput.cut(posting.title(), ApplicationInput.MAX_TITLE), jobUrl, posting.workMode(),
				ApplicationInput.cut(blankToNull(posting.location()), ApplicationInput.MAX_TEXT), Ist.today(clock),
				channel,
				contact == null ? null : ApplicationInput.cut(blankToNull(contact.name()), ApplicationInput.MAX_TEXT),
				contact == null ? null : ApplicationInput.cut(blankToNull(contact.role()), ApplicationInput.MAX_TEXT),
				contact == null ? null : ApplicationInput.prefillEmail(contact.email()),
				contact == null ? null : ApplicationInput.prefillPhone(contact.phone()), false);
		if (!fields.hasContact() && found.notFound() && found.contacts().isEmpty()) {
			fields = fields.withContactNotFound();
		}
		return fields;
	}

	/**
	 * "Open in Gmail" on a draft (AD-7): idempotent per draft. When the draft already has an open application, that
	 * one is returned with a fresh compose URL and nothing is written (also when its contact email has gone since: the
	 * URL then has no recipient). Otherwise an {@code APPLIED} application is recorded today, by email, with the chosen
	 * resume version, prefilled from the posting and the contact compose writes to, linked to the draft; the posting
	 * moves to {@code APPLIED} and the draft's edits are locked. The insert runs in a savepoint, so a duplicate from a
	 * racing click is rolled back alone and the winner's application returned.
	 * @throws ApplicationInput.InvalidApplicationException with no resume, or one no stored version has
	 * @throws ResponseStatusException 404 for an unknown draft; 409 when the posting has no contact email, or already
	 * has an open application that is not this draft's
	 */
	@Transactional
	FromDraftResponse fromDraft(FromDraftRequest request) {
		UUID draftId = request == null ? null : request.draftId();
		if (draftId == null) {
			throw new ApplicationInput.InvalidApplicationException("The draft is required.");
		}
		Compose compose = drafts.compose(draftId)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No draft with id " + draftId));
		Optional<ApplicationRow> open = store.openForDraft(draftId);
		if (open.isPresent()) {
			log.info("Draft {} already has open application {}; returned as it is", draftId, open.get().id());
			return FromDraftResponse.of(detail(open.get().id()), compose, false);
		}
		if (compose.to() == null) {
			throw new ResponseStatusException(HttpStatus.CONFLICT,
					"The posting has no contact email; add one under Contacts first.");
		}
		if (request.resumeHash() == null || request.resumeHash().isBlank()) {
			throw new ApplicationInput.InvalidApplicationException(
					"Choose the resume version you are attaching; upload one on the Resumes page first.");
		}
		String resumeHash = resumeHash(request.resumeHash());
		UUID postingId = compose.postingId();
		if (store.hasOpen(postingId)) {
			throw secondOpen();
		}
		PostingView posting = postings.find(postingId)
			.map(PostingDetail::posting)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No posting with id " + postingId));
		PostingContactsView found = contacts.ofPosting(postingId);
		Contact recipient = found.contacts()
			.stream()
			.filter(contact -> compose.to().equals(contact.email()))
			.findFirst()
			.orElse(null);
		ApplicationFields fields = prefill(posting, recipient, found, ApplicationChannel.EMAIL);
		UUID id;
		try {
			id = store.insertInSavepoint(postingId, draftId, fields, resumeHash, ApplicationStatus.APPLIED,
					StatusActor.USER, clock.instant());
		}
		catch (DuplicateKeyException ex) {
			// A click that raced this one recorded it first, or another application took the posting's slot.
			Optional<ApplicationRow> raced = store.openForDraft(draftId);
			if (raced.isPresent()) {
				return FromDraftResponse.of(detail(raced.get().id()), compose, false);
			}
			throw secondOpen();
		}
		boolean moved = stages.markApplied(postingId);
		activity.touch(postingId);
		drafts.markSent(draftId, true);
		log.info("Application {} sent from draft {} for posting {}; posting {}", id, draftId, postingId,
				moved ? "moved to APPLIED" : "already terminal, unchanged");
		return FromDraftResponse.of(detail(id), compose, true);
	}

	/** Tells drafting whether the draft still has an open application, after one of its applications changed. */
	private void syncDraft(UUID draftId) {
		draftSync.sync(draftId);
	}

	/**
	 * "Undo applied" on an application sent from a draft, while it is still {@code APPLIED}: appends a
	 * {@code WITHDRAWN} row noted "Undo applied", which frees the draft for another Open in Gmail. The posting stays
	 * {@code APPLIED}.
	 * @throws ResponseStatusException 404 for an unknown or removed application; 409 when it was not sent from a draft
	 * or is no longer Applied
	 */
	@Transactional
	TrackerApplicationDetail undoApplied(UUID id) {
		ApplicationRow row = store.lock(id).orElseThrow(() -> notFound(id));
		if (row.draftId() == null) {
			throw new ResponseStatusException(HttpStatus.CONFLICT,
					"Only an application sent with Open in Gmail can be undone; change its status instead.");
		}
		if (row.status() != ApplicationStatus.APPLIED) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "The application is “" + row.status().label()
					+ "” now, not Applied, so it can no longer be undone.");
		}
		store.changeStatus(id, ApplicationStatus.WITHDRAWN, StatusActor.USER, UNDO_APPLIED, clock.instant());
		syncDraft(row.draftId());
		if (row.postingId() != null) {
			activity.touch(row.postingId());
		}
		log.info("Application {}: applied undone (draft {})", id, row.draftId());
		return detail(id);
	}

	private TrackerApplicationDetail create(UUID postingId, ApplicationFields fields, String resumeHash,
			ApplicationStatus status) {
		UUID id;
		try {
			id = store.insert(postingId, fields, resumeHash, status, StatusActor.USER, clock.instant());
		}
		catch (DuplicateKeyException ex) {
			throw secondOpen();
		}
		if (postingId != null) {
			boolean moved = stages.markApplied(postingId);
			activity.touch(postingId);
			log.info("Application {} added for posting {} ({}); posting {}", id, postingId, status,
					moved ? "moved to APPLIED" : "already terminal, unchanged");
		}
		else {
			log.info("Application {} added with no posting ({})", id, status);
		}
		return detail(id);
	}

	/** Sets a new status, any but the current one, and appends it to the history. */
	@Transactional
	TrackerApplicationDetail changeStatus(UUID id, StatusChangeRequest request) {
		ApplicationRow row = store.lock(id).orElseThrow(() -> notFound(id));
		ApplicationStatus next = request == null ? null : request.status();
		if (next == null) {
			throw new ApplicationInput.InvalidApplicationException("Status is required.");
		}
		if (!row.status().canChangeTo(next)) {
			throw new ApplicationInput.InvalidApplicationException("The application is already “" + next.label() + "”; choose another status.");
		}
		try {
			store.changeStatus(id, next, StatusActor.USER, clock.instant());
		}
		catch (DuplicateKeyException ex) {
			throw secondOpen();
		}
		syncDraft(row.draftId());
		if (row.postingId() != null) {
			activity.touch(row.postingId());
		}
		log.info("Application {}: {} -> {}", id, row.status(), next);
		return detail(id);
	}

	/**
	 * "Mark replied": records the reply's IST date and who sent it, replacing any reply recorded before. From Applied,
	 * Referral requested, Referred or No response it appends a {@code REPLIED} row (actor {@code USER}); from any other
	 * status, Replied included, the status is kept and no row is appended. It counts as contact activity on the posting.
	 * @throws ApplicationInput.InvalidApplicationException with no one named, a name too long, a future date or one
	 * before the date applied
	 * @throws ResponseStatusException 404 for an unknown or removed application; 409 when moving a No-response one back
	 * to Replied would give its posting a second open application
	 */
	@Transactional
	TrackerApplicationDetail markReplied(UUID id, ReplyRequest request) {
		ApplicationRow row = store.lock(id).orElseThrow(() -> notFound(id));
		ApplicationInput.Reply reply = ApplicationInput.reply(request, row.fields().appliedAt(), Ist.today(clock));
		Instant now = clock.instant();
		store.setReply(id, reply.receivedAt(), reply.repliedBy(), now);
		boolean moved = row.status().replyMovesToReplied();
		if (moved) {
			try {
				store.changeStatus(id, ApplicationStatus.REPLIED, StatusActor.USER, now);
			}
			catch (DuplicateKeyException ex) {
				throw secondOpen();
			}
			syncDraft(row.draftId());
		}
		if (row.postingId() != null) {
			activity.touch(row.postingId());
		}
		log.info("Application {}: reply recorded ({}); {}", id, reply.receivedAt(),
				moved ? row.status() + " -> REPLIED" : "status " + row.status() + " kept");
		return detail(id);
	}

	/** "Clear reply": removes the reply's date and who replied; no history row, the status is kept. */
	@Transactional
	TrackerApplicationDetail clearReply(UUID id) {
		store.lock(id).orElseThrow(() -> notFound(id));
		store.clearReply(id, clock.instant());
		log.info("Application {}: reply cleared", id);
		return detail(id);
	}

	/**
	 * Replaces the fields other than the status and link. An absent resume keeps the current one; an explicit
	 * {@code null} clears it.
	 */
	@Transactional
	TrackerApplicationDetail edit(UUID id, ApplicationEditRequest request) {
		ApplicationRow row = store.lock(id).orElseThrow(() -> notFound(id));
		ApplicationFields fields = ApplicationInput.fields(request, row.fields().appliedAt(), row.fields().channel(),
				row.fields().workMode(), Ist.today(clock));
		String resumeHash = request.resumeHash() == null ? row.resumeHash()
				: resumeHash(request.resumeHash().orElse(null));
		store.updateFields(id, fields, resumeHash, clock.instant());
		if (!Objects.equals(row.resumeHash(), resumeHash)) {
			log.info("Application {}: resume {} -> {}", id, row.resumeHash(), resumeHash);
		}
		return detail(id);
	}

	/**
	 * The requested resume version's hash, {@code null} when none is given.
	 * @throws ApplicationInput.InvalidApplicationException when no stored version has that hash
	 */
	private String resumeHash(String requested) {
		if (requested == null || requested.isBlank()) {
			return null;
		}
		return resumes.find(requested.strip())
			.map(ResumeVersion::hash)
			.orElseThrow(() -> new ApplicationInput.InvalidApplicationException(
					"No stored resume version has that hash; upload it on the Resumes page first."));
	}

	/** Soft-deletes: hidden from every view, its posting's slot freed; the posting stays {@code APPLIED}. */
	@Transactional
	void remove(UUID id) {
		UUID draftId = store.find(id).map(ApplicationRow::draftId).orElse(null);
		if (!store.remove(id, clock.instant())) {
			throw notFound(id);
		}
		syncDraft(draftId);
		log.info("Application {} removed", id);
	}

	@Transactional(readOnly = true)
	TrackerApplicationDetail detail(UUID id) {
		ApplicationRow row = store.find(id).orElseThrow(() -> notFound(id));
		ResumeVersion resume = row.resumeHash() == null ? null : resumes.find(row.resumeHash()).orElse(null);
		return TrackerApplicationDetail.of(row, store.history(id), resume);
	}

	@Transactional(readOnly = true)
	TrackerApplications list(ApplicationFilter filter, ReferralProgress referral) {
		ApplicationFilter applied = referral == null ? filter
				: filter.withPostingIds(contacts.postingsWithReferral(referral));
		List<ApplicationRow> rows = store.search(applied);
		Map<UUID, ReferralProgress> progress = contacts.referralProgress(
				rows.stream().map(ApplicationRow::postingId).filter(Objects::nonNull).toList());
		List<TrackerApplication> found = rows.stream()
			.map(row -> TrackerApplication.of(row, row.postingId() == null ? null : progress.get(row.postingId())))
			.toList();
		return new TrackerApplications(found, store.companies());
	}

	private static String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value;
	}

	private static ResponseStatusException secondOpen() {
		return new ResponseStatusException(HttpStatus.CONFLICT,
				"The posting already has an open application; move that one to a final status or remove it first.");
	}

	private static ResponseStatusException notFound(UUID id) {
		return new ResponseStatusException(HttpStatus.NOT_FOUND, "No application with id " + id);
	}

}
