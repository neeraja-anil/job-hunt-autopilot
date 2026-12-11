package com.jobhunt.sourcing.source;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.jobhunt.platform.http.OutboundHttp;
import com.jobhunt.sourcing.DateSemantic;
import com.jobhunt.sourcing.WorkMode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Himalayas remote jobs (AD-2). For each profile search term it pages through
 * {@code /jobs/api/search?q=<term>&country=IN&sort=recent} and the same with {@code worldwide=true} in place of the
 * country. {@code pubDate} is the last-updated time, so its semantic is {@link DateSemantic#UPDATED}: a job counts as
 * new only by its id.
 * <p>
 * Paging stops after the first page whose every {@code pubDate} is older than {@code runStart - 48h}: {@code
 * sort=recent} orders by creation, and {@code pubDate} is never earlier than creation, so later pages hold only older
 * jobs. It also stops on an empty page, on the last page by {@code offset} and {@code totalCount}, and after
 * {@value #MAX_PAGES} pages.
 * <p>
 * Requests are spaced at least {@link #REQUEST_GAP} apart, to stay under the documented 60 requests a minute.
 * <p>
 * Terms: Apply uses the job's {@code applicationLink}, and the job's {@code guid} page is its credit link.
 */
@Component
public class HimalayasJobSource implements JobSource {

	public static final String NAME = "himalayas";

	static final String SEARCH_URL = "https://himalayas.app/jobs/api/search";

	static final int MAX_PAGES = 5;

	static final Duration RECENT = Duration.ofHours(48);

	static final Duration REQUEST_GAP = Duration.ofSeconds(1);

	private static final Logger log = LoggerFactory.getLogger(HimalayasJobSource.class);

	private final OutboundHttp http;

	private final Map<String, String> headers;

	private final Duration requestGap;

	@Autowired
	public HimalayasJobSource(OutboundHttp http, @Value("${jobhunt.sources.himalayas.api-key:}") String apiKey) {
		this(http, apiKey, REQUEST_GAP);
	}

	/** @param requestGap the pause before every request but a fetch's first; tests pass zero */
	HimalayasJobSource(OutboundHttp http, String apiKey, Duration requestGap) {
		this.http = http;
		this.requestGap = requestGap;
		Map<String, String> h = new LinkedHashMap<>();
		h.put("User-Agent", SourceJson.USER_AGENT);
		h.put("Accept", "application/json");
		if (apiKey != null && !apiKey.isBlank()) {
			h.put("Authorization", "Bearer " + apiKey.strip());
		}
		this.headers = Map.copyOf(h);
	}

	@Override
	public String name() {
		return NAME;
	}

	@Override
	public FetchBatch fetch(FetchContext context) {
		Instant cutoff = context.runStart().minus(RECENT);
		Map<String, NormalizedPosting> byGuid = new LinkedHashMap<>();
		Set<String> skipped = new HashSet<>();
		boolean firstRequest = true;
		for (String term : context.searchTerms()) {
			for (String scope : List.of("country=IN", "worldwide=true")) {
				for (int page = 1; page <= MAX_PAGES; page++) {
					if (!firstRequest) {
						pause();
					}
					firstRequest = false;
					URI uri = searchUri(term, scope, page);
					JsonNode root = SourceJson.getObject(http, "Himalayas", uri, headers);
					JsonNode jobs = SourceJson.requireArray(root, "jobs", "Himalayas", uri);
					if (jobs.isEmpty()) {
						break;
					}
					boolean allOld = true;
					for (JsonNode job : jobs) {
						Instant pubDate = pubDate(job);
						if (pubDate == null || !pubDate.isBefore(cutoff)) {
							allOld = false;
						}
						NormalizedPosting posting = map(job);
						if (posting == null) {
							skipped.add(job.toString());
						}
						else {
							byGuid.putIfAbsent(posting.externalId(), posting);
						}
					}
					if (allOld || isLastPage(root, jobs.size())) {
						break;
					}
					if (page == MAX_PAGES) {
						log.warn("Himalayas query '{}' ({}) still had recent jobs after {} pages; later pages are not"
								+ " collected", term, scope, MAX_PAGES);
					}
				}
			}
		}
		return new FetchBatch(new ArrayList<>(byGuid.values()), skipped.size());
	}

	/**
	 * Whether this page reaches {@code totalCount}. A page shorter than {@code limit} is not the last: the live API
	 * returned 19 of 20 on page 1 of 573 results.
	 */
	private static boolean isLastPage(JsonNode root, int jobs) {
		JsonNode offset = root.path("offset");
		JsonNode total = root.path("totalCount");
		return offset.canConvertToLong() && total.canConvertToLong() && offset.asLong() + jobs >= total.asLong();
	}

	private void pause() {
		if (requestGap.isZero() || requestGap.isNegative()) {
			return;
		}
		try {
			Thread.sleep(requestGap);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new SourceFetchException("Himalayas fetch was interrupted", ex);
		}
	}

	static URI searchUri(String term, String scope, int page) {
		return URI.create(SEARCH_URL + "?q=" + encode(term) + "&" + scope + "&sort=recent&page=" + page);
	}

	/** The posting, or {@code null} when the job lacks its guid, title or company. */
	static NormalizedPosting map(JsonNode job) {
		String guid = SourceJson.text(job, "guid");
		String title = SourceJson.text(job, "title");
		String company = SourceJson.text(job, "companyName");
		if (guid == null || title == null || company == null) {
			return null;
		}
		String applyUrl = SourceJson.text(job, "applicationLink");
		return new NormalizedPosting(NAME, guid, guid, applyUrl == null ? guid : applyUrl, company, title,
				WorkMode.REMOTE, "Remote", locationRestrictions(job.path("locationRestrictions")), pubDate(job),
				DateSemantic.UPDATED, HtmlText.toText(SourceJson.text(job, "description")),
				SalaryText.format(SourceJson.decimal(job, "minSalary"), SourceJson.decimal(job, "maxSalary"),
						SourceJson.text(job, "currency"), SourceJson.text(job, "salaryPeriod")),
				List.of());
	}

	/** Strings ({@code ["India"]}, as the live API returns) or {@code {name}} objects (as its docs describe). */
	private static List<String> locationRestrictions(JsonNode restrictions) {
		List<String> names = new ArrayList<>();
		if (restrictions.isArray()) {
			for (JsonNode restriction : restrictions) {
				String name = restriction.isObject() ? SourceJson.text(restriction, "name")
						: restriction.isString() ? restriction.asString().strip() : null;
				if (name != null && !name.isEmpty() && !names.contains(name)) {
					names.add(name);
				}
			}
		}
		return names;
	}

	/** {@code pubDate} in Unix seconds, or {@code null} when absent or not a number. */
	private static Instant pubDate(JsonNode job) {
		JsonNode value = job.path("pubDate");
		if (value.isNumber() && value.canConvertToLong()) {
			return Instant.ofEpochSecond(value.asLong());
		}
		return null;
	}

	private static String encode(String value) {
		return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
	}

}
