package com.jobhunt.sourcing.source;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.jobhunt.platform.http.AssistedSiteDenylist;

/**
 * The job ids and canonical job URLs of the assisted-only sites, read from a link's text only, never fetched (AD-9).
 * Shared by the pasted-URL identity ({@code PastedUrl}) and the alert-email parsers, so a job reached either way has
 * the same URL:
 * <ul>
 * <li>LinkedIn: {@code /jobs/view/<digits>} or {@code /jobs/view/<slug>-<digits>} after any path prefix (such as the
 * emails' {@code /comm}), or {@code currentJobId=<digits>} on any page; the job is
 * {@code https://www.linkedin.com/jobs/view/<digits>}.</li>
 * <li>Indeed: {@code jk=<key>} on any page of any indeed.* host; the job is
 * {@code https://in.indeed.com/viewjob?jk=<key>}.</li>
 * <li>Naukri: a path segment {@code job-listings-<slug>-<digits>}; the job id is the trailing digits and the job is
 * the link without its query or fragment.</li>
 * </ul>
 */
public final class JobLinks {

	private static final Pattern LINK = Pattern.compile("^(https?)://([^/?#]+)([^?#]*)(?:\\?([^#]*))?(?:#.*)?$",
			Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

	private static final Pattern LINKEDIN_VIEW = Pattern.compile("/jobs/view/(?:[^/]*-)?(\\d+)/*$");

	private static final Pattern LINKEDIN_CURRENT_JOB = Pattern.compile("(?:^|&)currentJobId=(\\d+)(?:&|$)");

	private static final Pattern INDEED_JK = Pattern.compile("(?:^|&)jk=([^&]+)(?:&|$)");

	private static final Pattern NAUKRI_LISTING = Pattern.compile("/job-listings-[^/]*?-(\\d+)/*$");

	private JobLinks() {
	}

	/** A job at one assisted site: its id there and its canonical URL. */
	public record Job(String id, String url) {
	}

	/** The LinkedIn job of a URL's parts; empty when it is not a LinkedIn job link. */
	public static Optional<Job> linkedIn(String host, String path, String query) {
		if (!site(host).equals(Optional.of("LinkedIn")) || !host.toLowerCase(Locale.ROOT).endsWith("linkedin.com")) {
			return Optional.empty();
		}
		Matcher current = LINKEDIN_CURRENT_JOB.matcher(query == null ? "" : query);
		if (current.find()) {
			return Optional.of(linkedInJob(current.group(1)));
		}
		Matcher view = LINKEDIN_VIEW.matcher(path == null ? "" : path);
		if (view.find()) {
			return Optional.of(linkedInJob(view.group(1)));
		}
		return Optional.empty();
	}

	/** The Indeed job of a URL's parts; empty when it is not an Indeed link with a {@code jk}. */
	public static Optional<Job> indeed(String host, String query) {
		if (!site(host).equals(Optional.of("Indeed"))) {
			return Optional.empty();
		}
		Matcher jk = INDEED_JK.matcher(query == null ? "" : query);
		if (jk.find() && !jk.group(1).isBlank()) {
			return Optional.of(new Job(jk.group(1), "https://in.indeed.com/viewjob?jk=" + jk.group(1)));
		}
		return Optional.empty();
	}

	/** The LinkedIn job of a whole link; empty when it is not one. */
	public static Optional<Job> linkedIn(String url) {
		return parts(url).flatMap(parts -> linkedIn(parts[1], parts[2], parts[3]));
	}

	/** The Indeed job of a whole link; empty when it is not one. */
	public static Optional<Job> indeed(String url) {
		return parts(url).flatMap(parts -> indeed(parts[1], parts[3]));
	}

	/** The Naukri job of a whole link: the trailing id of its {@code job-listings-…} segment, the link without query. */
	public static Optional<Job> naukri(String url) {
		return parts(url).flatMap(parts -> {
			if (!site(parts[1]).equals(Optional.of("Naukri"))) {
				return Optional.empty();
			}
			Matcher listing = NAUKRI_LISTING.matcher(parts[2]);
			if (!listing.find()) {
				return Optional.empty();
			}
			String path = parts[2].replaceAll("/+$", "");
			return Optional.of(new Job(listing.group(1),
					parts[0].toLowerCase(Locale.ROOT) + "://" + parts[1].toLowerCase(Locale.ROOT) + path));
		});
	}

	private static Job linkedInJob(String id) {
		return new Job(id, "https://www.linkedin.com/jobs/view/" + id);
	}

	private static Optional<String> site(String host) {
		if (host == null || host.isBlank()) {
			return Optional.empty();
		}
		try {
			return AssistedSiteDenylist.siteName(host.toLowerCase(Locale.ROOT));
		}
		catch (RuntimeException ex) {
			return Optional.empty();
		}
	}

	/** Scheme, host (without user info or port), path and query (or {@code null}); empty when not an http(s) link. */
	private static Optional<String[]> parts(String url) {
		if (url == null) {
			return Optional.empty();
		}
		Matcher link = LINK.matcher(url.strip());
		if (!link.matches()) {
			return Optional.empty();
		}
		String authority = link.group(2);
		String host = authority.substring(authority.lastIndexOf('@') + 1);
		int colon = host.lastIndexOf(':');
		if (colon >= 0 && !host.endsWith("]")) {
			host = host.substring(0, colon);
		}
		return Optional.of(new String[] { link.group(1), host, link.group(3), link.group(4) });
	}

}
