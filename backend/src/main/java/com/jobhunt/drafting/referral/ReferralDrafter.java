package com.jobhunt.drafting.referral;

import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import com.jobhunt.contacts.ContactQueries;
import com.jobhunt.contacts.ReferralCandidate;
import com.jobhunt.drafting.ReferralDraft;
import com.jobhunt.drafting.engine.ClaudeEngine;
import com.jobhunt.drafting.engine.FreeEngine;
import com.jobhunt.drafting.engine.ReferralChoice;
import com.jobhunt.drafting.template.DraftChecks;
import com.jobhunt.drafting.template.Placeholders;
import com.jobhunt.drafting.template.ReferralNotes;
import com.jobhunt.drafting.template.ReferralTemplates;
import com.jobhunt.platform.llm.LlmException;
import com.jobhunt.platform.llm.LlmNotConfiguredException;
import com.jobhunt.platform.llm.LlmPort;
import com.jobhunt.profile.CandidateProfile;
import com.jobhunt.sourcing.PostingCredit;
import com.jobhunt.sourcing.PostingDetail;
import com.jobhunt.sourcing.PostingForDrafting;
import com.jobhunt.sourcing.PostingQueries;
import com.jobhunt.sourcing.PostingView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Drafts a referral candidate's connection note and follow-up message (CAP-6, AD-11), on demand: when the user adds
 * the candidate, and again when they ask. Not a pipeline stage, and no Run is involved.
 * <ul>
 * <li><b>Note</b>: message-templates.md §2 filled with the candidate's first name, the posting's role title and
 * company, fitted in 199 characters by {@link ReferralNotes} (placeholders shortened, never a word cut). When it
 * cannot fit, there is no generated note and the user writes it by hand.</li>
 * <li><b>Message</b>: §3 filled with the first name, the full role title and company, {@code {job_url}} (the posting's
 * URL, else its apply URL; "the posting" for a job pasted with no URL), {@code {job_id}} (the first credit's external
 * id; "not listed" for a pasted job, whose id is only a hash) and {@code {match_point_1}}.</li>
 * <li><b>Match point</b>: with an API key, Claude's grounded bridge into the fact it cites; otherwise, or when Claude
 * fails or its answer is rejected, the free engine's best-matching fact ("You're looking for &lt;skills&gt;: &lt;fact
 * text&gt;"). The draft records which engine it used.</li>
 * <li><b>Checks</b>: no pay word and no unfilled placeholder in the template and engine text (what the posting says
 * of itself is not checked); a failure stores nothing.</li>
 * </ul>
 * The stored texts keep {@code {first_name}} unfilled ({@link ReferralReading} fills it when read), so they hold no
 * name. Each draft replaces the candidate's earlier one, edits included.
 */
@Service
public class ReferralDrafter {

	public static final String TEXT_ONLY_URL = "the posting";

	public static final String NO_JOB_ID = "not listed";

	private static final Logger log = LoggerFactory.getLogger(ReferralDrafter.class);

	private final ContactQueries contacts;

	private final PostingQueries postings;

	private final ReferralDraftStore store;

	private final LlmPort llm;

	private final CandidateProfile profile;

	private final FreeEngine free;

	private final ClaudeEngine claude;

	private final ReferralTemplates templates;

	private final Clock clock;

	ReferralDrafter(ContactQueries contacts, PostingQueries postings, ReferralDraftStore store, LlmPort llm,
			CandidateProfile profile, ReferralTemplates templates, Clock clock) {
		this.contacts = contacts;
		this.postings = postings;
		this.store = store;
		this.llm = llm;
		this.profile = profile;
		this.free = new FreeEngine(profile);
		this.claude = new ClaudeEngine(llm, profile);
		this.templates = templates;
		this.clock = clock;
	}

	/**
	 * Drafts the candidate's note and message and stores them, replacing any earlier draft, in a transaction of its
	 * own (so it can run once the candidate's own transaction has committed).
	 * @return the draft as read
	 * @throws ResponseStatusException 404 when there is no such candidate or posting
	 * @throws ReferralDraftFailedException when the draft fails its checks
	 */
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public ReferralDraft draft(UUID candidateId) {
		Objects.requireNonNull(candidateId, "candidateId");
		ReferralCandidate candidate = contacts.candidate(candidateId)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
					"No referral candidate with id " + candidateId));
		PostingDetail detail = postings.find(candidate.postingId())
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
					"No posting with id " + candidate.postingId()));
		PostingView posting = detail.posting();
		PostingForDrafting forDrafting = new PostingForDrafting(posting.id(), posting.title(), posting.company(),
				posting.location(), posting.workMode(), detail.description(), 0);
		ReferralChoice choice = choose(forDrafting);
		String greeting = ReferralNotes.greeting(candidate.name());

		Optional<ReferralNotes.Fitted> fitted = ReferralNotes.fit(templates.note(), greeting, posting.title(),
				posting.company());
		Map<String, String> noteValues = new HashMap<>();
		fitted.ifPresent(fit -> {
			noteValues.put(Placeholders.ROLE_TITLE, fit.roleTitle());
			noteValues.put(Placeholders.COMPANY, fit.company());
		});
		Optional<PostingCredit> credit = postings.credits(List.of(posting.id()))
			.getOrDefault(posting.id(), List.of())
			.stream()
			.findFirst();
		Map<String, String> messageValues = new HashMap<>();
		messageValues.put(Placeholders.ROLE_TITLE, posting.title().strip());
		messageValues.put(Placeholders.COMPANY, posting.company().strip());
		messageValues.put(Placeholders.JOB_URL, jobUrl(posting));
		messageValues.put(Placeholders.JOB_ID, jobId(credit.orElse(null)));
		messageValues.put(Placeholders.MATCH_POINT_1, choice.matchPoint().text());

		// The checks see the templates and the engine's text only: what the posting says of itself (title, company,
		// link, id) is the job's own text, and the greeting is the user's candidate.
		Map<String, String> checkedNote = Map.of(Placeholders.FIRST_NAME, "", Placeholders.ROLE_TITLE, "",
				Placeholders.COMPANY, "");
		Map<String, String> checkedMessage = new HashMap<>(messageValues);
		for (String posted : List.of(Placeholders.ROLE_TITLE, Placeholders.COMPANY, Placeholders.JOB_URL,
				Placeholders.JOB_ID)) {
			checkedMessage.put(posted, "");
		}
		checkedMessage.put(Placeholders.FIRST_NAME, "");
		List<String> problems = DraftChecks.referralProblems(Placeholders.fill(templates.note(), checkedNote),
				Placeholders.fill(templates.message(), checkedMessage));
		if (!problems.isEmpty()) {
			throw new ReferralDraftFailedException("The referral draft failed its checks: " + String.join("; ", problems));
		}

		// Stored with {first_name} left in: filled from the candidate's current name whenever read.
		String note = fitted.map(fit -> Placeholders.fill(templates.note(), noteValues)).orElse(null);
		String message = Placeholders.fill(templates.message(), messageValues);
		store.replace(candidateId, posting.id(), choice.engine(), choice.matchPoint().factId(), profile.version(), note,
				note == null ? ReferralNotes.TOO_LONG : null, message, clock.instant());
		log.info("Referral candidate {} (posting {}): {} draft citing {}{}", candidateId, posting.id(), choice.engine(),
				choice.matchPoint().factId(), note == null ? "; the note cannot fit" : "");
		return store.forCandidate(candidateId)
			.map(stored -> ReferralReading.render(stored, candidate.name()))
			.orElseThrow(() -> new IllegalStateException("referral draft of " + candidateId + " vanished"));
	}

	/** Claude's grounded bridge when a key is set; the free engine otherwise, or when Claude fails or is rejected. */
	private ReferralChoice choose(PostingForDrafting posting) {
		if (llm.configured()) {
			try {
				return claude.chooseReferralPoint(posting);
			}
			catch (LlmNotConfiguredException ex) {
				log.info("Referral draft for posting {}: no API key after all; the free engine drafts it", posting.id());
			}
			catch (LlmException ex) {
				log.warn("Referral draft for posting {}: Claude failed or was rejected ({}); the free engine drafts it",
						posting.id(), ex.getMessage());
			}
		}
		return free.chooseReferralPoint(posting);
	}

	/** The posting's URL, else its apply URL; "the posting" for a job pasted with no URL. */
	static String jobUrl(PostingView posting) {
		if (posting.url() != null && !posting.url().isBlank()) {
			return posting.url().strip();
		}
		if (posting.applyUrl() != null && !posting.applyUrl().isBlank()) {
			return posting.applyUrl().strip();
		}
		return TEXT_ONLY_URL;
	}

	/** The first credit's external id; "not listed" for a pasted job, whose id is a hash, or when there is none. */
	static String jobId(PostingCredit credit) {
		if (credit == null || credit.pasted() || credit.externalId() == null || credit.externalId().isBlank()) {
			return NO_JOB_ID;
		}
		return credit.externalId().strip();
	}

	/** The draft failed its checks; nothing was stored. */
	public static final class ReferralDraftFailedException extends RuntimeException {

		ReferralDraftFailedException(String message) {
			super(message);
		}

	}

}
