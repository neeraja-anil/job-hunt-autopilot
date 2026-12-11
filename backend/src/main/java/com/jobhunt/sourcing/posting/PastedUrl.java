package com.jobhunt.sourcing.posting;

import java.net.IDN;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.jobhunt.platform.http.AssistedSiteDenylist;
import com.jobhunt.sourcing.PastedPostingRejectedException;
import com.jobhunt.sourcing.PostingIntake;
import com.jobhunt.sourcing.source.JobLinks;

/**
 * A pasted job URL: checked, encoded, and normalized for its identity (AD-17). Only parsed, never fetched (AD-9).
 * <p>
 * Browser-copied URLs are accepted as they come: a non-ASCII (IDN) host is converted with {@link IDN#toASCII}, hosts
 * may have underscores, and characters a URI may not hold (spaces, {@code |}, {@code {}}, non-ASCII…) are
 * percent-encoded as UTF-8. That encoded form is the stored link.
 * <p>
 * The identity form: scheme and host lower-cased, a default port ({@code :80} for http, {@code :443} for https) dropped,
 * the fragment dropped, trailing slashes of the path dropped, and the tracking parameters {@code utm_*}, {@code trk},
 * {@code refId}, {@code trackingId} and {@code src} (any case) removed; every other parameter is kept, in order. A
 * LinkedIn job ({@code /jobs/view/<slug>-<digits>}, {@code /jobs/view/<digits>}, after any path prefix such as
 * {@code /comm}, or any page with
 * {@code currentJobId=<digits>}) is {@code https://www.linkedin.com/jobs/view/<digits>}, and an Indeed job (any page
 * with {@code jk=<id>}) is {@code https://in.indeed.com/viewjob?jk=<id>}, and a Naukri listing
 * ({@code job-listings-<slug>-<digits>}) is its link without the query. So the same job copied from two pages is one
 * posting.
 */
final class PastedUrl {

	private static final Set<String> TRACKING = Set.of("trk", "refid", "trackingid", "src");

	private static final Pattern SCHEME = Pattern.compile("^([A-Za-z][A-Za-z0-9+.-]*):(.*)$", Pattern.DOTALL);

	/** After {@code scheme:}: {@code //authority}, then path, query and fragment. */
	private static final Pattern HIERARCHICAL = Pattern.compile("^//([^/?#]*)([^?#]*)(?:\\?([^#]*))?(?:#(.*))?$",
			Pattern.DOTALL);

	private static final Pattern DNS_HOST = Pattern.compile("^[a-z0-9_-]+(?:\\.[a-z0-9_-]+)*\\.?$");

	private static final Pattern IPV6_HOST = Pattern.compile("^\\[[0-9a-f:.]+\\]$");

	/** Characters a URI may hold as they are; {@code %} is kept only when it starts an escape. */
	private static final String ALLOWED = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-._~:/?#[]@!$&'()*+,;=";

	private PastedUrl() {
	}

	/**
	 * The URL as stored: stripped and encoded; {@code null} when blank.
	 * @throws PastedPostingRejectedException when it is too long, not {@code http(s)}, or has no valid host
	 */
	static String checked(String url) {
		if (url == null || url.isBlank()) {
			return null;
		}
		String stripped = url.strip();
		if (stripped.length() > PostingIntake.MAX_URL) {
			throw new PastedPostingRejectedException("The URL is longer than " + PostingIntake.MAX_URL + " characters.");
		}
		return parse(stripped).link();
	}

	/** The identity form of a {@link #checked} URL. */
	static String normalized(String url) {
		Parts parts = parse(url);
		String canonical = canonicalJob(parts);
		if (canonical != null) {
			return canonical;
		}
		StringBuilder out = new StringBuilder(parts.scheme()).append("://");
		if (parts.userInfo() != null) {
			out.append(parts.userInfo()).append('@');
		}
		out.append(parts.host());
		if (parts.port() != null && !(parts.scheme().equals("http") && parts.port().equals("80"))
				&& !(parts.scheme().equals("https") && parts.port().equals("443"))) {
			out.append(':').append(parts.port());
		}
		String path = parts.path();
		int end = path.length();
		while (end > 0 && path.charAt(end - 1) == '/') {
			end--;
		}
		out.append(path, 0, end);
		String query = withoutTracking(parts.query());
		if (!query.isEmpty()) {
			out.append('?').append(query);
		}
		return out.toString();
	}

	/** The assisted-only site the URL is on ("LinkedIn", "Naukri", "Indeed"…); empty otherwise, or if unparseable. */
	static Optional<String> siteName(String url) {
		try {
			return AssistedSiteDenylist.siteName(parse(url.strip()).host());
		}
		catch (PastedPostingRejectedException ex) {
			return Optional.empty();
		}
	}

	/**
	 * The one URL of a LinkedIn, Indeed or Naukri job, whatever page it was copied from ({@link JobLinks}, shared with
	 * the alert emails); {@code null} for any other.
	 */
	private static String canonicalJob(Parts parts) {
		return JobLinks.linkedIn(parts.host(), parts.path(), parts.query())
			.or(() -> JobLinks.indeed(parts.host(), parts.query()))
			.or(() -> JobLinks.naukri(parts.scheme() + "://" + parts.host() + parts.path()
					+ (parts.query() == null ? "" : "?" + parts.query())))
			.map(JobLinks.Job::url)
			.orElse(null);
	}

	private static String withoutTracking(String rawQuery) {
		if (rawQuery == null || rawQuery.isEmpty()) {
			return "";
		}
		List<String> kept = new ArrayList<>();
		for (String parameter : rawQuery.split("&")) {
			if (parameter.isEmpty()) {
				continue;
			}
			int equals = parameter.indexOf('=');
			String name = (equals < 0 ? parameter : parameter.substring(0, equals)).toLowerCase(Locale.ROOT);
			if (!name.startsWith("utm_") && !TRACKING.contains(name)) {
				kept.add(parameter);
			}
		}
		return String.join("&", kept);
	}

	/**
	 * A URL split into its parts, each encoded: scheme lower-cased; host in ASCII, lower-cased; the rest as given,
	 * with characters a URI may not hold percent-encoded.
	 */
	private static Parts parse(String url) {
		Matcher scheme = SCHEME.matcher(url);
		String name = scheme.matches() ? scheme.group(1).toLowerCase(Locale.ROOT) : "";
		if (!name.equals("http") && !name.equals("https")) {
			throw new PastedPostingRejectedException("The URL must start with http:// or https://.");
		}
		Matcher rest = HIERARCHICAL.matcher(scheme.group(2));
		if (!rest.matches()) {
			throw new PastedPostingRejectedException("The URL has no host name.");
		}
		String authority = rest.group(1);
		int at = authority.lastIndexOf('@');
		String userInfo = at < 0 ? null : encode(authority.substring(0, at));
		String hostPort = authority.substring(at + 1);
		String host;
		String port = null;
		if (hostPort.startsWith("[")) {
			int close = hostPort.indexOf(']');
			host = close < 0 ? hostPort : hostPort.substring(0, close + 1);
			String after = close < 0 ? "" : hostPort.substring(close + 1);
			if (after.startsWith(":")) {
				port = after.substring(1);
			}
			else if (!after.isEmpty()) {
				throw new PastedPostingRejectedException("The URL's host name is not valid.");
			}
		}
		else {
			int colon = hostPort.lastIndexOf(':');
			host = colon < 0 ? hostPort : hostPort.substring(0, colon);
			port = colon < 0 ? null : hostPort.substring(colon + 1);
		}
		host = asciiHost(host);
		if (port != null && port.isEmpty()) {
			port = null;
		}
		if (port != null && (!port.matches("\\d{1,5}") || Integer.parseInt(port) > 65_535)) {
			throw new PastedPostingRejectedException("The URL's port is not valid.");
		}
		return new Parts(name, userInfo, host, port, encode(rest.group(2)), rest.group(3) == null ? null
				: encode(rest.group(3)), rest.group(4) == null ? null : encode(rest.group(4)));
	}

	private static String asciiHost(String host) {
		if (host.isEmpty()) {
			throw new PastedPostingRejectedException("The URL has no host name.");
		}
		String lower = host.toLowerCase(Locale.ROOT);
		if (IPV6_HOST.matcher(lower).matches()) {
			return lower;
		}
		String ascii;
		try {
			ascii = IDN.toASCII(lower, IDN.ALLOW_UNASSIGNED).toLowerCase(Locale.ROOT);
		}
		catch (IllegalArgumentException ex) {
			throw new PastedPostingRejectedException("The URL's host name is not valid.");
		}
		if (!DNS_HOST.matcher(ascii).matches()) {
			throw new PastedPostingRejectedException("The URL's host name is not valid.");
		}
		return ascii;
	}

	/** Percent-encodes (as UTF-8) every character a URI may not hold; escapes already there are kept. */
	private static String encode(String text) {
		StringBuilder out = new StringBuilder(text.length());
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c == '%' && i + 2 < text.length() && isHex(text.charAt(i + 1)) && isHex(text.charAt(i + 2))) {
				out.append(c);
			}
			else if (c < 128 && ALLOWED.indexOf(c) >= 0) {
				out.append(c);
			}
			else {
				int end = Character.isHighSurrogate(c) && i + 1 < text.length() ? i + 2 : i + 1;
				for (byte b : text.substring(i, end).getBytes(StandardCharsets.UTF_8)) {
					out.append('%').append(String.format("%02X", b & 0xff));
				}
				i = end - 1;
			}
		}
		return out.toString();
	}

	private static boolean isHex(char c) {
		return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
	}

	/** @param path never {@code null}; @param query and fragment {@code null} when absent */
	private record Parts(String scheme, String userInfo, String host, String port, String path, String query,
			String fragment) {

		/** The whole URL, encoded. */
		String link() {
			StringBuilder out = new StringBuilder(scheme).append("://");
			if (userInfo != null) {
				out.append(userInfo).append('@');
			}
			out.append(host);
			if (port != null) {
				out.append(':').append(port);
			}
			out.append(path);
			if (query != null) {
				out.append('?').append(query);
			}
			if (fragment != null) {
				out.append('#').append(fragment);
			}
			return out.toString();
		}

	}

}
