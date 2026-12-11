package com.jobhunt.sourcing.source;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;

import com.jobhunt.platform.http.OutboundHttp;
import com.jobhunt.sourcing.DateSemantic;
import com.jobhunt.sourcing.WorkMode;
import org.jsoup.parser.Parser;
import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Greenhouse company boards: {@code GET https://boards-api.greenhouse.io/v1/boards/{token}/jobs?content=true}, keyless
 * (the Job Board API's GET endpoints need no authentication). {@code updated_at} is the last-updated time
 * ({@link DateSemantic#UPDATED}), so a job counts as new only by its id. {@code content} is entity-escaped HTML. The
 * list has no remote or workplace field, so the work mode is {@link WorkMode#UNKNOWN}.
 */
@Component
public class GreenhouseJobSource extends AtsBoardSource {

	static final String BOARDS_URL = "https://boards-api.greenhouse.io/v1/boards/";

	@Autowired
	public GreenhouseJobSource(OutboundHttp http) {
		this(http, REQUEST_GAP);
	}

	GreenhouseJobSource(OutboundHttp http, Duration requestGap) {
		super(http, requestGap);
	}

	@Override
	public AtsType ats() {
		return AtsType.GREENHOUSE;
	}

	@Override
	URI boardUri(String token) {
		return URI.create(BOARDS_URL + token + "/jobs?content=true");
	}

	@Override
	JsonNode jobs(JsonNode root, URI uri) {
		if (!root.isObject()) {
			throw new SourceFetchException("Greenhouse returned JSON that is not an object for " + uri);
		}
		return SourceJson.requireArray(root, "jobs", "Greenhouse", uri);
	}

	/** The posting, or {@code null} without an id, a title or an {@code absolute_url}. */
	@Override
	NormalizedPosting map(WatchedBoard board, JsonNode job) {
		String id = SourceJson.text(job, "id");
		String title = SourceJson.text(job, "title");
		String url = SourceJson.text(job, "absolute_url");
		if (id == null || title == null || url == null) {
			return null;
		}
		String content = SourceJson.text(job, "content");
		String description = content == null ? null : HtmlText.toText(Parser.unescapeEntities(content, false));
		return new NormalizedPosting(name(), externalId(board, id), url, url, board.company(), title,
				WorkMode.UNKNOWN, location(SourceJson.text(job.path("location"), "name")), List.of(),
				updatedAt(SourceJson.text(job, "updated_at")), DateSemantic.UPDATED, description, null, List.of());
	}

	/** ISO-8601 with an offset; {@code null} when absent or unreadable. */
	static Instant updatedAt(String value) {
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
