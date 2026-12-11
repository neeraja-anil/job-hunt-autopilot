package com.jobhunt.sourcing.watchlist;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import com.jobhunt.sourcing.source.AtsType;

/**
 * Recognizes a company's board on a known ATS from a link (AD-19): {@code boards.greenhouse.io/{t}},
 * {@code job-boards.greenhouse.io/{t}}, {@code jobs.lever.co/{t}}, {@code jobs.ashbyhq.com/{t}} and
 * {@code apply.workable.com/{t}}, over http or https, with any path after the token (a job's page names its board).
 * Greenhouse's embedded board ({@code /embed/job_board?for={t}}, {@code /embed/job_app?for={t}&token=…}) names it in
 * {@code for}. Only parsed, never fetched. Any other host, the EU hosts included, is not a board.
 */
public final class BoardUrls {

	/** A board token as stored: lower case letters, digits, {@code .}, {@code _} and {@code -}, at most 100. */
	static final Pattern TOKEN = Pattern.compile("[a-z0-9][a-z0-9._-]{0,99}");

	private static final Map<String, AtsType> HOSTS = Map.of("boards.greenhouse.io", AtsType.GREENHOUSE,
			"job-boards.greenhouse.io", AtsType.GREENHOUSE, "jobs.lever.co", AtsType.LEVER, "jobs.ashbyhq.com",
			AtsType.ASHBY, "apply.workable.com", AtsType.WORKABLE);

	private BoardUrls() {
	}

	/**
	 * A board named by a link.
	 * @param ats the ATS
	 * @param token the board token, in lower case
	 */
	public record Board(AtsType ats, String token) {
	}

	/** The board the link is on; empty for any other link, or one that cannot be parsed. */
	public static Optional<Board> parse(String link) {
		if (link == null || link.isBlank()) {
			return Optional.empty();
		}
		URI uri;
		try {
			uri = new URI(link.strip());
		}
		catch (URISyntaxException ex) {
			return Optional.empty();
		}
		String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
		if (!scheme.equals("https") && !scheme.equals("http")) {
			return Optional.empty();
		}
		String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
		if (host.endsWith(".")) {
			host = host.substring(0, host.length() - 1);
		}
		AtsType ats = HOSTS.get(host);
		if (ats == null) {
			return Optional.empty();
		}
		String path = uri.getPath() == null ? "" : uri.getPath();
		String[] segments = path.replaceFirst("^/+", "").split("/");
		String first = segments.length == 0 ? "" : segments[0];
		if (ats == AtsType.GREENHOUSE && first.equalsIgnoreCase("embed")) {
			first = queryParameter(uri.getRawQuery(), "for");
		}
		else if (ats == AtsType.WORKABLE && (first.equalsIgnoreCase("j") || first.equalsIgnoreCase("api"))) {
			// apply.workable.com/j/{shortcode} is a job without its account; /api/… is not a board page.
			return Optional.empty();
		}
		return token(first).map(token -> new Board(ats, token));
	}

	/** The token in lower case, when it is a valid one. */
	public static Optional<String> token(String raw) {
		if (raw == null) {
			return Optional.empty();
		}
		String token = raw.strip().toLowerCase(Locale.ROOT);
		return TOKEN.matcher(token).matches() ? Optional.of(token) : Optional.empty();
	}

	private static String queryParameter(String rawQuery, String name) {
		if (rawQuery == null) {
			return null;
		}
		for (String parameter : rawQuery.split("&")) {
			int equals = parameter.indexOf('=');
			if (equals > 0 && parameter.substring(0, equals).equals(name)) {
				return parameter.substring(equals + 1);
			}
		}
		return null;
	}

}
