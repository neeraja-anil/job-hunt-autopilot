package com.jobhunt.drafting.user;

import java.time.Clock;
import java.util.UUID;
import java.util.regex.Pattern;

import com.jobhunt.drafting.PostingDraft;
import com.jobhunt.drafting.store.DraftStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * The user's edits of a draft (AD-11): saved beside the generated text, which never changes, or reset to it. A saved
 * subject or body equal to the generated one (as read, greeting filled) is stored as no edit, and is not held to the
 * length limits. A draft with an open application sent from it cannot be edited or reset: undo applied first.
 */
@Service
class DraftEdits {

	static final int MAX_SUBJECT = 300;

	static final int MAX_BODY = 20_000;

	static final String SENT = "Sent drafts can't be edited; undo applied first.";

	/** A line break of any kind, which a subject cannot have. */
	private static final Pattern LINE_BREAK = Pattern.compile("[\\n\\r\\u0085\\u2028\\u2029]");

	private static final Logger log = LoggerFactory.getLogger(DraftEdits.class);

	private final DraftStore store;

	private final DraftReading reading;

	private final Clock clock;

	DraftEdits(DraftStore store, DraftReading reading, Clock clock) {
		this.store = store;
		this.reading = reading;
		this.clock = clock;
	}

	@Transactional
	DraftView save(UUID id, DraftEditRequest request) {
		PostingDraft draft = editable(id);
		String subject = request == null || request.subject() == null ? "" : request.subject().strip();
		String body = request == null || request.body() == null ? ""
				: request.body().replace("\r\n", "\n").stripTrailing();
		if (subject.isEmpty() || body.isBlank()) {
			throw new InvalidDraftException("The subject and the body are both required.");
		}
		boolean generatedSubject = subject.equals(draft.generatedSubject());
		boolean generatedBody = body.equals(draft.generatedBody());
		if (!generatedSubject && LINE_BREAK.matcher(subject).find()) {
			throw new InvalidDraftException("The subject must be one line.");
		}
		if (!generatedSubject && subject.length() > MAX_SUBJECT) {
			throw new InvalidDraftException("The subject is longer than " + MAX_SUBJECT + " characters.");
		}
		if (!generatedBody && body.length() > MAX_BODY) {
			throw new InvalidDraftException("The body is longer than " + MAX_BODY + " characters.");
		}
		store.updateEdits(id, generatedSubject ? null : subject, generatedBody ? null : body, clock.instant());
		log.info("Draft {} edited", id);
		return view(id);
	}

	@Transactional
	DraftView reset(UUID id) {
		editable(id);
		store.updateEdits(id, null, null, clock.instant());
		log.info("Draft {} reset to the generated text", id);
		return view(id);
	}

	/** The draft as read, when it may be edited. */
	private PostingDraft editable(UUID id) {
		PostingDraft draft = store.find(id).map(reading::render).orElseThrow(() -> notFound(id));
		if (draft.sent()) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, SENT);
		}
		return draft;
	}

	private DraftView view(UUID id) {
		return DraftView.of(store.find(id).map(reading::render).orElseThrow(() -> notFound(id)));
	}

	private static ResponseStatusException notFound(UUID id) {
		return new ResponseStatusException(HttpStatus.NOT_FOUND, "No draft with id " + id);
	}

	static final class InvalidDraftException extends RuntimeException {

		InvalidDraftException(String message) {
			super(message);
		}

	}

}
