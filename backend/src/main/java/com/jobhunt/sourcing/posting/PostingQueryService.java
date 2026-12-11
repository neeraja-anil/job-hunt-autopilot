package com.jobhunt.sourcing.posting;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.jobhunt.sourcing.DropReason;
import com.jobhunt.sourcing.PostingCredit;
import com.jobhunt.sourcing.PostingDetail;
import com.jobhunt.sourcing.PostingPage;
import com.jobhunt.sourcing.PostingQueries;
import com.jobhunt.sourcing.PostingSearch;
import com.jobhunt.sourcing.PostingSearch.StageMatch;
import com.jobhunt.sourcing.PostingView;
import com.jobhunt.sourcing.Stage;
import com.jobhunt.sourcing.source.alerts.AlertJobSource;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** {@link PostingQueries} on {@code sourcing_posting} and {@code sourcing_posting_source}. Query-only. */
@Service
class PostingQueryService implements PostingQueries {

	private final PostingRepository postings;

	private final PostingSourceRepository sources;

	private final Clock clock;

	private final EntityManager entities;

	PostingQueryService(PostingRepository postings, PostingSourceRepository sources, Clock clock,
			EntityManager entities) {
		this.postings = postings;
		this.sources = sources;
		this.clock = clock;
		this.entities = entities;
	}

	@Override
	@Transactional(readOnly = true)
	public List<PostingView> firstSeenSince(Collection<Stage> stages, Instant since) {
		Objects.requireNonNull(since, "since");
		List<Stage> wanted = stages.stream().filter(Objects::nonNull).distinct().toList();
		if (wanted.isEmpty()) {
			return List.of();
		}
		return postings.viewsInStages(wanted, micros(since));
	}

	@Override
	@Transactional(readOnly = true)
	public List<PostingView> restoredAwaitingScoreFirstSeenSince(Instant since) {
		Objects.requireNonNull(since, "since");
		return postings.restoredNewViews(micros(since));
	}

	@Override
	@Transactional(readOnly = true)
	public List<PostingView> droppedFirstSeenSince(DropReason reason, Instant since) {
		Objects.requireNonNull(reason, "reason");
		Objects.requireNonNull(since, "since");
		return postings.droppedViews(reason, micros(since));
	}

	@Override
	@Transactional(readOnly = true)
	public PostingPage search(PostingSearch search, int limit) {
		Objects.requireNonNull(search, "search");
		if (limit < 0) {
			throw new IllegalArgumentException("limit must not be negative");
		}
		Map<String, Object> params = new LinkedHashMap<>();
		String where = where(search, params);
		TypedQuery<Long> count = entities.createQuery("select count(p) from Posting p" + where, Long.class);
		params.forEach(count::setParameter);
		long total = count.getSingleResult();
		if (total == 0 || limit == 0) {
			return new PostingPage(List.of(), total);
		}
		TypedQuery<PostingView> found = entities
			.createQuery(PostingRepository.VIEW + where + " order by p.firstSeenAt desc, p.id", PostingView.class)
			.setMaxResults(limit);
		params.forEach(found::setParameter);
		return new PostingPage(found.getResultList(), total);
	}

	/** The JPQL {@code where} clause of a search (empty when it has no criteria), filling in its parameters. */
	private static String where(PostingSearch search, Map<String, Object> params) {
		List<String> criteria = new ArrayList<>();
		String text = search.text() == null ? "" : search.text().strip();
		if (!text.isEmpty()) {
			params.put("text", "%" + likeEscaped(text.toLowerCase(Locale.ROOT)) + "%");
			criteria.add("(lower(p.title) like :text escape '!' or lower(p.company) like :text escape '!'"
					+ " or lower(coalesce(p.location, '')) like :text escape '!')");
		}
		if (search.window() != null) {
			// Stored as new by one of the sources within the window: its source row and the posting were stored at
			// the same instant (a duplicate credited later has a later source row).
			params.put("sourceNames", search.sourceNames());
			params.put("from", micros(search.window().from()));
			params.put("to", micros(search.window().to()));
			criteria.add("p.firstSeenAt between :from and :to and exists (select 1 from PostingSource s"
					+ " where s.postingId = p.id and s.sourceName in :sourceNames and s.firstSeenAt = p.firstSeenAt)");
		}
		else if (!search.sourceNames().isEmpty()) {
			params.put("sourceNames", search.sourceNames());
			criteria.add("exists (select 1 from PostingSource s where s.postingId = p.id"
					+ " and s.sourceName in :sourceNames)");
		}
		if (!search.stages().isEmpty()) {
			List<String> matches = new ArrayList<>();
			for (StageMatch match : search.stages()) {
				int n = matches.size();
				params.put("stage" + n, match.stage());
				StringBuilder clause = new StringBuilder("(p.stage = :stage" + n);
				if (match.dropReason() != null) {
					params.put("dropReason" + n, match.dropReason());
					clause.append(" and p.dropReason = :dropReason").append(n);
				}
				if (match.restored() != null) {
					clause.append(match.restored() ? " and p.restoredAt is not null" : " and p.restoredAt is null");
				}
				matches.add(clause.append(')').toString());
			}
			criteria.add("(" + String.join(" or ", matches) + ")");
		}
		return criteria.isEmpty() ? "" : " where " + String.join(" and ", criteria);
	}

	/** {@code text} with LIKE's wildcards and the {@code !} escape character escaped by {@code !}. */
	private static String likeEscaped(String text) {
		return text.replace("!", "!!").replace("%", "!%").replace("_", "!_");
	}

	@Override
	@Transactional(readOnly = true)
	public List<String> creditedSourceNames() {
		return entities
			.createQuery("select distinct s.sourceName from PostingSource s order by s.sourceName", String.class)
			.getResultList();
	}

	@Override
	public Set<String> creditNamesOf(String runSourceName) {
		Objects.requireNonNull(runSourceName, "runSourceName");
		return AlertJobSource.NAME.equals(runSourceName) ? AlertJobSource.creditNames() : Set.of(runSourceName);
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<PostingDetail> find(UUID postingId) {
		Objects.requireNonNull(postingId, "postingId");
		return postings.findById(postingId).map(PostingQueryService::detail);
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<UUID> findByDedupeKey(String company, String title, String location) {
		return postings
			.findFirstByNormalizedCompanyAndNormalizedTitleAndNormalizedLocationAndFirstSeenAtGreaterThanEqualOrderByFirstSeenAtAscIdAsc(
					Normalization.company(company), Normalization.title(title), Normalization.location(location, List.of()),
					micros(clock.instant().minus(PostingStore.DEDUPE_WINDOW)))
			.map(Posting::id);
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<Stage> stageOf(UUID postingId) {
		Objects.requireNonNull(postingId, "postingId");
		return postings.stageOf(postingId);
	}

	@Override
	@Transactional(readOnly = true)
	public Map<UUID, List<PostingCredit>> credits(Collection<UUID> postingIds) {
		List<UUID> ids = postingIds.stream().filter(Objects::nonNull).distinct().toList();
		if (ids.isEmpty()) {
			return Map.of();
		}
		Map<UUID, List<PostingCredit>> credits = new LinkedHashMap<>();
		for (PostingSource source : sources.findByPostingIds(ids)) {
			credits.computeIfAbsent(source.postingId(), id -> new ArrayList<>())
				.add(credit(source));
		}
		credits.replaceAll((id, list) -> List.copyOf(list));
		return credits;
	}

	/** A paste's credit names the assisted site its URL is on, if any (AD-9: the name only; nothing is requested). */
	private static PostingCredit credit(PostingSource source) {
		String site = null;
		if (PostingCredit.PASTE.equals(source.sourceName()) && source.sourceUrl() != null) {
			site = PastedUrl.siteName(source.sourceUrl()).orElse(null);
		}
		return new PostingCredit(source.sourceName(), source.sourceUrl(), site, source.externalId());
	}

	private static PostingDetail detail(Posting posting) {
		return new PostingDetail(new PostingView(posting.id(), posting.url(), posting.applyUrl(), posting.title(),
				posting.company(), posting.location(), posting.workMode(), posting.salaryText(), posting.postedAt(),
				posting.firstSeenAt(), posting.stage(), posting.dropReason(), posting.restoredAt()),
				posting.description());
	}

	private static Instant micros(Instant instant) {
		return instant.truncatedTo(ChronoUnit.MICROS);
	}

}
