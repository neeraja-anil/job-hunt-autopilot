package com.jobhunt.inbox.postings;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.jobhunt.contacts.Contact;
import com.jobhunt.contacts.ContactQueries;
import com.jobhunt.contacts.ContactSummary;
import com.jobhunt.contacts.PostingContactsView;
import com.jobhunt.contacts.PostingReferrals;
import com.jobhunt.contacts.ReferralCandidate;
import com.jobhunt.drafting.DraftQueries;
import com.jobhunt.drafting.PostingDraft;
import com.jobhunt.drafting.ReferralDraft;
import com.jobhunt.drafting.ReferralDraftQueries;
import com.jobhunt.pipeline.RunHistory;
import com.jobhunt.pipeline.RunSummary;
import com.jobhunt.platform.Ist;
import com.jobhunt.profile.CandidateProfile;
import com.jobhunt.profile.CandidateProfile.Thresholds;
import com.jobhunt.scoring.PostingScore;
import com.jobhunt.scoring.ScoreQueries;
import com.jobhunt.sourcing.DropReason;
import com.jobhunt.sourcing.PostingCredit;
import com.jobhunt.sourcing.PostingDetail;
import com.jobhunt.sourcing.PostingPage;
import com.jobhunt.sourcing.PostingQueries;
import com.jobhunt.sourcing.PostingSearch;
import com.jobhunt.sourcing.PostingView;
import com.jobhunt.sourcing.Stage;
import com.jobhunt.tracking.Applications;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Composes the morning view from {@link PostingQueries}, {@link ScoreQueries}, {@link ContactQueries},
 * {@link DraftQueries}, {@link ReferralDraftQueries}, {@link Applications} and {@link RunHistory} (AD-18), with each
 * score's band from the {@link CandidateProfile}'s thresholds.
 * Query-only: every read of one request comes from one snapshot, so a posting's stage, score and credits agree.
 */
@Service
class InboxPostingsService {

	/** At most this many postings per list, the best by {@link InboxView#ORDER}. */
	static final int MAX_RESULTS = 200;

	static final Set<Stage> QUALIFYING = Arrays.stream(Stage.values())
		.filter(Stage::qualifying)
		.collect(Collectors.toCollection(() -> EnumSet.noneOf(Stage.class)));

	private final PostingQueries postings;

	private final ScoreQueries scores;

	private final ContactQueries contacts;

	private final Applications applications;

	private final DraftQueries drafts;

	private final ReferralDraftQueries referralDrafts;

	private final RunHistory runs;

	private final Thresholds thresholds;

	private final Clock clock;

	InboxPostingsService(PostingQueries postings, ScoreQueries scores, ContactQueries contacts,
			Applications applications, DraftQueries drafts, ReferralDraftQueries referralDrafts, RunHistory runs,
			CandidateProfile profile, Clock clock) {
		this.postings = postings;
		this.scores = scores;
		this.contacts = contacts;
		this.applications = applications;
		this.drafts = drafts;
		this.referralDrafts = referralDrafts;
		this.runs = runs;
		this.thresholds = profile.thresholds();
		this.clock = clock;
	}

	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	InboxPostings list(InboxView view) {
		Instant since = view.since(clock.instant());
		// The whole window is read (it is at most 7 days), sorted, then cut, so an older high score is never cut.
		List<PostingView> found = switch (view) {
			case TODAY, WEEK -> Stream.concat(postings.firstSeenSince(QUALIFYING, since).stream(),
					postings.restoredAwaitingScoreFirstSeenSince(since).stream()).toList();
			case BELOW -> postings.droppedFirstSeenSince(DropReason.BELOW_THRESHOLD, since);
			case DISMISSED -> postings.droppedFirstSeenSince(DropReason.USER_DISMISSED, since);
		};
		List<UUID> ids = found.stream().map(PostingView::id).toList();
		Map<UUID, PostingScore> scored = scores.scoresFor(ids);
		Map<UUID, List<PostingCredit>> credits = postings.credits(ids);
		Map<UUID, ContactSummary> contacted = contacts.summaries(ids);
		List<InboxPosting> listed = found.stream()
			.map(posting -> posting(posting, scored.get(posting.id()), credits.getOrDefault(posting.id(), List.of()),
					contacted.getOrDefault(posting.id(), ContactSummary.NONE), thresholds))
			.sorted(InboxView.ORDER)
			.limit(MAX_RESULTS)
			.toList();
		OffsetDateTime lastRun = runs.lastFullRun().map(run -> ist(run.startedAt())).orElse(null);
		return new InboxPostings(listed, lastRun);
	}

	/**
	 * The All jobs view (CAP-19): every stored posting matching the filters, newest first seen first, the first 200.
	 * @param text in the title, company or location, case-insensitively; {@code null} or blank for any
	 * @param source a source name, as credited or as a Run names it ({@code alerts} covers the alert sites);
	 * {@code null} for any
	 * @param status {@code null} for any
	 * @param runId with {@code source}: only that source's postings first stored during that Run (from its start to its
	 * finish, or now while it runs), the Run's "New" postings; {@code null} for any time
	 * @return empty when there is no Run {@code runId}
	 */
	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	Optional<AllPostings> all(String text, String source, AllJobsStatus status, UUID runId) {
		if (runId != null && source == null) {
			throw new IllegalArgumentException("A run filter needs a source");
		}
		PostingSearch.Window window = null;
		OffsetDateTime runStartedAt = null;
		if (runId != null) {
			Optional<RunSummary> run = runs.find(runId);
			if (run.isEmpty()) {
				return Optional.empty();
			}
			Instant finished = run.get().finishedAt();
			window = new PostingSearch.Window(run.get().startedAt(), finished == null ? clock.instant() : finished);
			runStartedAt = ist(run.get().startedAt());
		}
		PostingPage page = postings.search(new PostingSearch(text,
				source == null ? Set.of() : postings.creditNamesOf(source), window,
				status == null ? List.of() : status.stages()), MAX_RESULTS);
		List<UUID> ids = page.postings().stream().map(PostingView::id).toList();
		Map<UUID, PostingScore> scored = scores.scoresFor(ids);
		Map<UUID, List<PostingCredit>> credits = postings.credits(ids);
		Map<UUID, ContactSummary> contacted = contacts.summaries(ids);
		List<InboxPosting> listed = page.postings()
			.stream()
			.map(posting -> posting(posting, scored.get(posting.id()), credits.getOrDefault(posting.id(), List.of()),
					contacted.getOrDefault(posting.id(), ContactSummary.NONE), thresholds))
			.toList();
		return Optional.of(new AllPostings(listed, page.total(), postings.creditedSourceNames(), runStartedAt));
	}

	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	Optional<InboxPostingDetail> detail(UUID postingId) {
		return postings.find(postingId).map(this::detail);
	}

	private InboxPostingDetail detail(PostingDetail found) {
		PostingView posting = found.posting();
		PostingScore score = scores.scoresFor(List.of(posting.id())).get(posting.id());
		List<PostingCredit> credits = postings.credits(List.of(posting.id())).getOrDefault(posting.id(), List.of());
		PostingContactsView contacted = contacts.ofPosting(posting.id());
		ContactSummary summary = new ContactSummary(contacted.contacts().size(), contacted.notFound());
		// People links are for a posting the user may still write to; contacts can only be entered on one of those.
		List<InboxPeopleSearchLink> links = posting.stage().qualifying() ? contacts.peopleSearchLinks(posting.company())
			.stream()
			.map(link -> new InboxPeopleSearchLink(link.label(), link.url()))
			.toList() : List.of();
		return new InboxPostingDetail(posting(posting, score, credits, summary, thresholds),
				score == null ? List.of() : score.insights(), score == null ? null : score.experienceFit(),
				found.description(), posting.applyUrl(), ist(posting.restoredAt()),
				contacted.contacts().stream().map(InboxPostingsService::contact).toList(), links,
				contacted.purged() && contacted.contacts().isEmpty(),
				applications.forPosting(posting.id())
					.map(applied -> new InboxApplication(applied.id(), applied.appliedAt(), applied.status(),
							applied.draftId() != null))
					.orElse(null),
				drafts.forPosting(posting.id()).map(InboxPostingsService::draft).orElse(null), referrals(posting),
				runs.anyRunning());
	}

	/** The Referrals section: searches and candidates for a posting the user may still ask about (qualifying or applied). */
	private InboxReferrals referrals(PostingView posting) {
		boolean open = posting.stage().qualifying() || posting.stage() == Stage.APPLIED;
		PostingReferrals referrals = contacts.referrals(posting.id());
		Map<UUID, ReferralDraft> drafted = referralDrafts.forCandidates(referrals.candidates());
		List<InboxPeopleSearchLink> links = open ? contacts.referralSearchLinks(posting.company())
			.stream()
			.map(link -> new InboxPeopleSearchLink(link.label(), link.url()))
			.toList() : List.of();
		return new InboxReferrals(links,
				referrals.candidates().stream().map(candidate -> candidate(candidate, drafted.get(candidate.id()))).toList(),
				open, referrals.removed());
	}

	private static InboxReferralCandidate candidate(ReferralCandidate candidate, ReferralDraft draft) {
		return new InboxReferralCandidate(candidate.id(), candidate.name(), candidate.role(), candidate.profileUrl(),
				candidate.notes(), candidate.state(), ist(candidate.stateChangedAt()),
				draft == null ? null
						: new InboxReferralDraft(draft.id(), draft.engine(), draft.factId(), draft.note(),
								draft.generatedNote(), draft.noteProblem(), draft.message(), draft.generatedMessage(),
								draft.edited(), ist(draft.createdAt())));
	}

	private static InboxDraft draft(PostingDraft draft) {
		return new InboxDraft(draft.id(), draft.engine(), draft.factIds(), draft.subject(), draft.body(),
				draft.generatedSubject(), draft.generatedBody(), draft.edited(), ist(draft.createdAt()), draft.sent());
	}

	private static InboxContact contact(Contact contact) {
		return new InboxContact(contact.id(), contact.origin(), contact.sourceName(), contact.name(), contact.role(),
				contact.profileUrl(), contact.email(), contact.phone());
	}

	static InboxPosting posting(PostingView posting, PostingScore score, List<PostingCredit> credits,
			ContactSummary contacts, Thresholds thresholds) {
		boolean scored = score != null && score.score() != null;
		return new InboxPosting(posting.id(), posting.title(), posting.company(), posting.location(),
				posting.workMode(), posting.salaryText(), ist(posting.postedAt()), ist(posting.firstSeenAt()),
				posting.stage(), posting.dropReason(), scored ? score.score() : null, scored ? score.kind() : null,
				scored ? score.engine() : null,
				scored ? ScoreBand.of(score.kind(), score.score(), score.disqualifier() != null, thresholds) : null,
				score == null ? null : score.summary(),
				posting.stage() == Stage.NEW && posting.restoredAt() != null, score != null && score.userRestored(),
				score == null ? null : score.disqualifier(), score == null ? null : score.prefilterRule(),
				credits.stream().map(credit -> new InboxCredit(credit.sourceName(), credit.sourceUrl(), credit.site())).toList(),
				contacts.count(), contacts.notFound());
	}

	private static OffsetDateTime ist(Instant instant) {
		return instant == null ? null : instant.atZone(Ist.ZONE).toOffsetDateTime();
	}

}
