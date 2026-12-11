package com.jobhunt.sourcing.source;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;

import com.jobhunt.platform.http.OutboundHttp;
import com.jobhunt.sourcing.DateSemantic;
import com.jobhunt.sourcing.WorkMode;
import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Ashby company boards: {@code GET https://api.ashbyhq.com/posting-api/job-board/{token}}, the keyless public posting
 * API. {@code publishedAt} is when the job was (last) published ({@link DateSemantic#PUBLISHED}). {@code workplaceType}
 * gives the work mode, else {@code isRemote: true} means remote. A job with {@code isListed: false} is left out.
 */
@Component
public class AshbyJobSource extends AtsBoardSource {

	static final String BOARD_URL = "https://api.ashbyhq.com/posting-api/job-board/";

	@Autowired
	public AshbyJobSource(OutboundHttp http) {
		this(http, REQUEST_GAP);
	}

	AshbyJobSource(OutboundHttp http, Duration requestGap) {
		super(http, requestGap);
	}

	@Override
	public AtsType ats() {
		return AtsType.ASHBY;
	}

	@Override
	URI boardUri(String token) {
		return URI.create(BOARD_URL + token);
	}

	@Override
	JsonNode jobs(JsonNode root, URI uri) {
		if (!root.isObject()) {
			throw new SourceFetchException("Ashby returned JSON that is not an object for " + uri);
		}
		return SourceJson.requireArray(root, "jobs", "Ashby", uri);
	}

	@Override
	boolean listed(JsonNode job) {
		JsonNode listed = job.path("isListed");
		return !(listed.isBoolean() && !listed.asBoolean());
	}

	/** The posting, or {@code null} without an id, a title or a {@code jobUrl}. */
	@Override
	NormalizedPosting map(WatchedBoard board, JsonNode job) {
		String id = SourceJson.text(job, "id");
		String title = SourceJson.text(job, "title");
		String url = SourceJson.text(job, "jobUrl");
		if (id == null || title == null || url == null) {
			return null;
		}
		String applyUrl = SourceJson.text(job, "applyUrl");
		String html = SourceJson.text(job, "descriptionHtml");
		String description = html != null ? HtmlText.toText(html) : SourceJson.text(job, "descriptionPlain");
		return new NormalizedPosting(name(), externalId(board, id), url, applyUrl == null ? url : applyUrl,
				board.company(), title, workMode(job), location(SourceJson.text(job, "location")), List.of(),
				publishedAt(SourceJson.text(job, "publishedAt")), DateSemantic.PUBLISHED, description, null, List.of());
	}

	/** {@code workplaceType} ({@code OnSite}, {@code Remote}, {@code Hybrid}); without it, {@code isRemote: true}. */
	static WorkMode workMode(JsonNode job) {
		String type = SourceJson.text(job, "workplaceType");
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
		JsonNode remote = job.path("isRemote");
		return remote.isBoolean() && remote.asBoolean() ? WorkMode.REMOTE : WorkMode.UNKNOWN;
	}

	/** ISO-8601 with an offset ({@code 2024-03-04T14:29:08.532+00:00}); {@code null} when absent or unreadable. */
	static Instant publishedAt(String value) {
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
