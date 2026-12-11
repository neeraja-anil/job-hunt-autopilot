package com.jobhunt.sourcing.checklist;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import com.jobhunt.platform.Ist;
import com.jobhunt.profile.CandidateProfile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The daily search-link checklist (AD-21). A day is created once, on the first view of its IST date, from the profile
 * as it stands then; later views and restarts read the same links. Only "opened" ticks change.
 */
@Service
class SearchChecklistService {

	private static final Logger log = LoggerFactory.getLogger(SearchChecklistService.class);

	private final ChecklistDayRepository days;

	private final SearchLinkRepository links;

	private final CandidateProfile profile;

	private final Clock clock;

	private final TransactionTemplate readOnly;

	private final TransactionTemplate readWrite;

	SearchChecklistService(ChecklistDayRepository days, SearchLinkRepository links, CandidateProfile profile,
			Clock clock, PlatformTransactionManager transactionManager) {
		this.days = days;
		this.links = links;
		this.profile = profile;
		this.clock = clock;
		this.readOnly = new TransactionTemplate(transactionManager);
		this.readOnly.setReadOnly(true);
		this.readWrite = new TransactionTemplate(transactionManager);
	}

	/** Today's checklist, by the IST date of the platform clock, created on first view. */
	SearchChecklist today() {
		LocalDate istDate = Ist.today(clock);
		return find(istDate).orElseGet(() -> create(istDate));
	}

	/** Ticks or clears a link; empty when no link has this id. */
	Optional<SearchLinkView> setOpened(UUID linkId, boolean opened) {
		return readWrite.execute(status -> links.findById(linkId).map(link -> {
			link.markOpened(opened, clock.instant());
			return link.toView();
		}));
	}

	private Optional<SearchChecklist> find(LocalDate istDate) {
		return readOnly.execute(status -> days.findByIstDate(istDate).map(SearchChecklistService::toView));
	}

	/**
	 * Two concurrent first views both get here; the unique {@code ist_date} lets exactly one insert win, and the
	 * loser reads the winner's day.
	 */
	private SearchChecklist create(LocalDate istDate) {
		try {
			return readWrite.execute(status -> {
				ChecklistDay day = new ChecklistDay(istDate, clock.instant());
				ChecklistLinkPlanner.plan(profile).forEach(link -> day.addLink(link.site(), link.label(), link.url()));
				SearchChecklist view = toView(days.saveAndFlush(day));
				log.info("Created the search checklist for {} with {} links (profile {})", istDate,
						view.links().size(), profile.version().substring(0, 12));
				return view;
			});
		}
		catch (DataIntegrityViolationException race) {
			log.debug("Another first view created the search checklist for {}; reading it", istDate);
			return find(istDate).orElseThrow(() -> race);
		}
	}

	private static SearchChecklist toView(ChecklistDay day) {
		return new SearchChecklist(day.istDate(), day.links().stream().map(SearchLink::toView).toList());
	}

}
