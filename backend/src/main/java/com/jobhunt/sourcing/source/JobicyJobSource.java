package com.jobhunt.sourcing.source;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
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

import org.springframework.stereotype.Component;

/**
 * Jobicy remote jobs (AD-2). Takes the whole 7-day "Software Engineering" feed
 * ({@code /api/jobs?count=100&industry=engineering}), following {@code nextCursor} to the end, at most
 * {@value #MAX_PAGES} pages: {@code tag} matches titles only and finds too little, so the scoring prefilter drops
 * the off-target jobs. {@code pubDate} is the original publish time ({@link DateSemantic#PUBLISHED}).
 * <p>
 * Terms: credit Jobicy and send Apply to the job's Jobicy page, so {@code url} is both the credit and the apply link.
 */
@Component
public class JobicyJobSource implements JobSource {

	public static final String NAME = "jobicy";

	static final String FEED_URL = "https://jobicy.com/api/jobs?count=100&industry=engineering";

	static final int MAX_PAGES = 10;

	private static final Logger log = LoggerFactory.getLogger(JobicyJobSource.class);

	private static final Map<String, String> HEADERS = Map.of("User-Agent", SourceJson.USER_AGENT, "Accept",
			"application/json");

	private final OutboundHttp http;

	public JobicyJobSource(OutboundHttp http) {
		this.http = http;
	}

	@Override
	public String name() {
		return NAME;
	}

	@Override
	public FetchBatch fetch(FetchContext context) {
		Map<String, NormalizedPosting> byId = new LinkedHashMap<>();
		Set<String> skipped = new HashSet<>();
		String cursor = null;
		for (int page = 1; page <= MAX_PAGES; page++) {
			URI uri = feedUri(cursor);
			JsonNode root = SourceJson.getObject(http, "Jobicy", uri, HEADERS);
			for (JsonNode job : SourceJson.requireArray(root, "jobs", "Jobicy", uri)) {
				NormalizedPosting posting = map(job);
				if (posting == null) {
					skipped.add(job.toString());
				}
				else {
					byId.putIfAbsent(posting.externalId(), posting);
				}
			}
			cursor = SourceJson.text(root, "nextCursor");
			JsonNode hasMore = root.path("hasMore");
			if (cursor == null || (hasMore.isBoolean() && !hasMore.asBoolean())) {
				break;
			}
			if (page == MAX_PAGES) {
				log.warn("Jobicy still has more jobs after {} pages; the rest of the feed is not collected", MAX_PAGES);
			}
		}
		return new FetchBatch(new ArrayList<>(byId.values()), skipped.size());
	}

	static URI feedUri(String cursor) {
		return URI.create(cursor == null ? FEED_URL
				: FEED_URL + "&cursor=" + URLEncoder.encode(cursor, StandardCharsets.UTF_8).replace("+", "%20"));
	}

	/** The posting, or {@code null} when the job lacks its id, url, title, company or a readable {@code pubDate}. */
	static NormalizedPosting map(JsonNode job) {
		String id = SourceJson.text(job, "id");
		String url = SourceJson.text(job, "url");
		String title = SourceJson.text(job, "jobTitle");
		String company = SourceJson.text(job, "companyName");
		Instant pubDate = pubDate(SourceJson.text(job, "pubDate"));
		if (id == null || url == null || title == null || company == null || pubDate == null) {
			return null;
		}
		return new NormalizedPosting(NAME, id, url, url, company, title, WorkMode.REMOTE, "Remote",
				locationRestrictions(job.path("jobGeo")), pubDate, DateSemantic.PUBLISHED,
				HtmlText.toText(SourceJson.text(job, "jobDescription")),
				SalaryText.format(SourceJson.decimal(job, "salaryMin"), SourceJson.decimal(job, "salaryMax"),
						SourceJson.text(job, "salaryCurrency"), SourceJson.text(job, "salaryPeriod")),
				List.of());
	}

	/** {@code jobGeo} ("USA, Canada", or a list), without "Anywhere", which means no restriction. */
	private static List<String> locationRestrictions(JsonNode geo) {
		List<String> parts = new ArrayList<>();
		if (geo.isString()) {
			parts.addAll(List.of(geo.asString().split(",")));
		}
		else if (geo.isArray()) {
			geo.forEach(item -> {
				if (item.isString()) {
					parts.add(item.asString());
				}
			});
		}
		List<String> names = new ArrayList<>();
		for (String part : parts) {
			String name = part.strip();
			if (!name.isEmpty() && !name.equalsIgnoreCase("Anywhere") && !names.contains(name)) {
				names.add(name);
			}
		}
		return names;
	}

	/** ISO-8601 with an offset, as the API documents; anything else is unreadable ({@code null}). */
	static Instant pubDate(String value) {
		if (value == null) {
			return null;
		}
		try {
			return OffsetDateTime.parse(value).toInstant();
		}
		catch (DateTimeParseException ex) {
			return null;
		}
	}

}
