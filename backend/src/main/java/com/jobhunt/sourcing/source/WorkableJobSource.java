package com.jobhunt.sourcing.source;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.jobhunt.platform.Ist;
import com.jobhunt.platform.http.OutboundHttp;
import com.jobhunt.sourcing.DateSemantic;
import com.jobhunt.sourcing.WorkMode;
import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Workable company boards: {@code GET https://www.workable.com/api/accounts/{token}?details=true}, the keyless public
 * accounts endpoint (it redirects to {@code apply.workable.com}; the platform client follows it). {@code published_on}
 * is a date with no time ({@link DateSemantic#DATE_ONLY}): {@code postedAt} is the start of that IST day.
 * {@code workplace_type} ({@code on_site}, {@code hybrid}, {@code remote}) gives the work mode, else
 * {@code telecommuting: true} means remote. The job's id is its {@code shortcode}.
 */
@Component
public class WorkableJobSource extends AtsBoardSource {

	static final String ACCOUNTS_URL = "https://www.workable.com/api/accounts/";

	@Autowired
	public WorkableJobSource(OutboundHttp http) {
		this(http, REQUEST_GAP);
	}

	WorkableJobSource(OutboundHttp http, Duration requestGap) {
		super(http, requestGap);
	}

	@Override
	public AtsType ats() {
		return AtsType.WORKABLE;
	}

	@Override
	URI boardUri(String token) {
		return URI.create(ACCOUNTS_URL + token + "?details=true");
	}

	@Override
	JsonNode jobs(JsonNode root, URI uri) {
		if (!root.isObject()) {
			throw new SourceFetchException("Workable returned JSON that is not an object for " + uri);
		}
		return SourceJson.requireArray(root, "jobs", "Workable", uri);
	}

	/** The posting, or {@code null} without a {@code shortcode}, a title or a {@code url}. */
	@Override
	NormalizedPosting map(WatchedBoard board, JsonNode job) {
		String id = SourceJson.text(job, "shortcode");
		String title = SourceJson.text(job, "title");
		String url = SourceJson.text(job, "url");
		if (id == null || title == null || url == null) {
			return null;
		}
		String applyUrl = SourceJson.text(job, "application_url");
		WorkMode workMode = workMode(job);
		return new NormalizedPosting(name(), externalId(board, id), url, applyUrl == null ? url : applyUrl,
				board.company(), title, workMode, location(location(job, workMode)), List.of(),
				publishedOn(SourceJson.text(job, "published_on")), DateSemantic.DATE_ONLY,
				HtmlText.toText(descriptionHtml(job)), null, List.of());
	}

	static WorkMode workMode(JsonNode job) {
		String type = SourceJson.text(job, "workplace_type");
		if (type != null) {
			switch (type.toLowerCase(Locale.ROOT).replace("-", "").replace("_", "")) {
				case "remote":
					return WorkMode.REMOTE;
				case "hybrid":
					return WorkMode.HYBRID;
				case "onsite":
					return WorkMode.ONSITE;
				default:
					break;
			}
		}
		JsonNode telecommuting = job.path("telecommuting");
		return telecommuting.isBoolean() && telecommuting.asBoolean() ? WorkMode.REMOTE : WorkMode.UNKNOWN;
	}

	/** "City, State, Country" from the parts present; "Remote" for a remote job naming none. */
	private static String location(JsonNode job, WorkMode workMode) {
		List<String> parts = new ArrayList<>();
		for (String field : List.of("city", "state", "country")) {
			String part = SourceJson.text(job, field);
			if (part != null && !parts.contains(part)) {
				parts.add(part);
			}
		}
		if (parts.isEmpty()) {
			return workMode == WorkMode.REMOTE ? "Remote" : null;
		}
		return String.join(", ", parts);
	}

	private static String descriptionHtml(JsonNode job) {
		StringBuilder html = new StringBuilder();
		for (String field : List.of("description", "requirements", "benefits")) {
			String part = SourceJson.text(job, field);
			if (part != null) {
				html.append("<div>").append(part).append("</div>");
			}
		}
		return html.isEmpty() ? null : html.toString();
	}

	/** {@code yyyy-MM-dd} as the start of that IST day; {@code null} when absent or unreadable. */
	static Instant publishedOn(String value) {
		if (value == null) {
			return null;
		}
		try {
			return LocalDate.parse(value).atStartOfDay(Ist.ZONE).toInstant();
		}
		catch (DateTimeParseException ex) {
			return null;
		}
	}

}
