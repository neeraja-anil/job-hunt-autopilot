package com.jobhunt.sourcing.source;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

import com.jobhunt.platform.http.OutboundHttp;
import com.jobhunt.sourcing.DateSemantic;
import com.jobhunt.sourcing.WorkMode;
import org.jsoup.nodes.Entities;
import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Lever company boards: {@code GET https://api.lever.co/v0/postings/{token}?mode=json}, keyless (Lever's docs say
 * published postings "may be scraped by third parties"). Global host only, never the EU one. {@code createdAt} is the
 * creation time in epoch milliseconds ({@link DateSemantic#PUBLISHED}); {@code workplaceType} gives the work mode. The
 * description is the posting's description, its lists and its closing section.
 */
@Component
public class LeverJobSource extends AtsBoardSource {

	static final String POSTINGS_URL = "https://api.lever.co/v0/postings/";

	@Autowired
	public LeverJobSource(OutboundHttp http) {
		this(http, REQUEST_GAP);
	}

	LeverJobSource(OutboundHttp http, Duration requestGap) {
		super(http, requestGap);
	}

	@Override
	public AtsType ats() {
		return AtsType.LEVER;
	}

	@Override
	URI boardUri(String token) {
		return URI.create(POSTINGS_URL + token + "?mode=json");
	}

	/** Lever answers a bare array of postings. */
	@Override
	JsonNode jobs(JsonNode root, URI uri) {
		if (!root.isArray()) {
			throw new SourceFetchException("Lever returned JSON that is not an array for " + uri);
		}
		return root;
	}

	/** The posting, or {@code null} without an id, a title ({@code text}) or a {@code hostedUrl}. */
	@Override
	NormalizedPosting map(WatchedBoard board, JsonNode job) {
		String id = SourceJson.text(job, "id");
		String title = SourceJson.text(job, "text");
		String url = SourceJson.text(job, "hostedUrl");
		if (id == null || title == null || url == null) {
			return null;
		}
		String applyUrl = SourceJson.text(job, "applyUrl");
		JsonNode salary = job.path("salaryRange");
		return new NormalizedPosting(name(), externalId(board, id), url, applyUrl == null ? url : applyUrl,
				board.company(), title, workMode(SourceJson.text(job, "workplaceType")), location(location(job)),
				List.of(), createdAt(job), DateSemantic.PUBLISHED, HtmlText.toText(descriptionHtml(job)),
				salary.isObject() ? SalaryText.format(SourceJson.decimal(salary, "min"),
						SourceJson.decimal(salary, "max"), SourceJson.text(salary, "currency"),
						period(SourceJson.text(salary, "interval"))) : null,
				List.of());
	}

	/** {@code remote}, {@code hybrid}, {@code onsite} (or {@code on-site}); anything else, {@code unspecified} too, is unknown. */
	static WorkMode workMode(String workplaceType) {
		if (workplaceType == null) {
			return WorkMode.UNKNOWN;
		}
		return switch (workplaceType.toLowerCase(Locale.ROOT).replace("-", "").replace("_", "")) {
			case "remote" -> WorkMode.REMOTE;
			case "hybrid" -> WorkMode.HYBRID;
			case "onsite" -> WorkMode.ONSITE;
			default -> WorkMode.UNKNOWN;
		};
	}

	private static String location(JsonNode job) {
		JsonNode categories = job.path("categories");
		String location = SourceJson.text(categories, "location");
		if (location != null) {
			return location;
		}
		JsonNode all = categories.path("allLocations");
		if (all.isArray() && !all.isEmpty() && all.get(0).isString()) {
			return all.get(0).asString();
		}
		return null;
	}

	/** {@code createdAt} in epoch milliseconds; {@code null} when absent or not a number. */
	private static Instant createdAt(JsonNode job) {
		JsonNode value = job.path("createdAt");
		return value.isNumber() && value.canConvertToLong() ? Instant.ofEpochMilli(value.asLong()) : null;
	}

	/** {@code description}, then each list as a heading and its items, then {@code additional}. */
	private static String descriptionHtml(JsonNode job) {
		StringBuilder html = new StringBuilder();
		String description = SourceJson.text(job, "description");
		if (description != null) {
			html.append("<div>").append(description).append("</div>");
		}
		JsonNode lists = job.path("lists");
		if (lists.isArray()) {
			for (JsonNode list : lists) {
				String heading = SourceJson.text(list, "text");
				String items = SourceJson.text(list, "content");
				if (heading != null) {
					html.append("<h3>").append(Entities.escape(heading)).append("</h3>");
				}
				if (items != null) {
					html.append("<ul>").append(items).append("</ul>");
				}
			}
		}
		String additional = SourceJson.text(job, "additional");
		if (additional != null) {
			html.append("<div>").append(additional).append("</div>");
		}
		return html.isEmpty() ? null : html.toString();
	}

	/** Lever's {@code interval} ({@code per-year-salary}, {@code per-hour-wage}…) as a period word. */
	static String period(String interval) {
		if (interval == null) {
			return null;
		}
		String lower = interval.toLowerCase(Locale.ROOT);
		for (String unit : List.of("year", "month", "week", "day", "hour")) {
			if (lower.contains(unit)) {
				return unit;
			}
		}
		return null;
	}

}
