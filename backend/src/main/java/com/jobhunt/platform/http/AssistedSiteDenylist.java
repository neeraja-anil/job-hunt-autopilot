package com.jobhunt.platform.http;

import java.net.IDN;
import java.net.URI;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.google.common.net.InetAddresses;
import com.google.common.net.InternetDomainName;

/**
 * Assisted-only sites (AD-9): the application never sends automated requests to these domains or their
 * subdomains; links to them are only generated as text for the user to open.
 * <p>
 * A host is blocked when its registrable domain ({@link InternetDomainName#topPrivateDomain()}) equals a listed
 * domain, or when that registrable domain's first label is {@code indeed} (any TLD). Look-alikes such as
 * {@code notlinkedin.com} or {@code linkedin.com.evil.io} have a different registrable domain and are allowed.
 */
public final class AssistedSiteDenylist {

	/** Registrable domains of assisted-only sites, plus every {@code indeed.*} domain. */
	public static final Set<String> DOMAINS = Set.of("linkedin.com", "lnkd.in", "licdn.com", "naukri.com",
			"wellfound.com", "cutshort.io", "instahyre.com", "foundit.in", "hirist.tech", "technopark.in");

	private static final String INDEED_LABEL = "indeed";

	/** The display name of each listed domain's site; any {@code indeed.*} domain is "Indeed". */
	private static final Map<String, String> SITE_NAMES = Map.ofEntries(Map.entry("linkedin.com", "LinkedIn"),
			Map.entry("lnkd.in", "LinkedIn"), Map.entry("licdn.com", "LinkedIn"), Map.entry("naukri.com", "Naukri"),
			Map.entry("wellfound.com", "Wellfound"), Map.entry("cutshort.io", "Cutshort"),
			Map.entry("instahyre.com", "Instahyre"), Map.entry("foundit.in", "foundit"),
			Map.entry("hirist.tech", "hirist"), Map.entry("technopark.in", "Technopark"));

	private AssistedSiteDenylist() {
	}

	/** Whether the URI's host is an assisted-only site. URIs without a host are not considered assisted. */
	public static boolean isAssisted(URI uri) {
		return uri.getHost() != null && isAssisted(uri.getHost());
	}

	/** Whether the host (a DNS name or IP literal, case-insensitive) is an assisted-only site. */
	public static boolean isAssisted(String host) {
		return matchedDomain(host).isPresent();
	}

	/**
	 * The display name of the assisted-only site the URI is on ("LinkedIn", "Naukri", "Indeed"…), matched as
	 * {@link #isAssisted(URI)} matches; empty when it is not on one. Only names the site: nothing is requested.
	 */
	public static Optional<String> siteName(URI uri) {
		return uri.getHost() == null ? Optional.empty() : siteName(uri.getHost());
	}

	/** The display name of the assisted-only site the host (a DNS name, case-insensitive) belongs to; empty when none. */
	public static Optional<String> siteName(String host) {
		return matchedDomain(host)
			.map(domain -> SITE_NAMES.getOrDefault(domain, domain.startsWith(INDEED_LABEL + ".") ? "Indeed" : domain));
	}

	/** The listed (or {@code indeed.*}) registrable domain the host belongs to; empty when none. */
	private static Optional<String> matchedDomain(String host) {
		String normalized = normalize(host);
		if (normalized.isEmpty() || isIpLiteral(normalized)) {
			return Optional.empty();
		}
		// Exact or dot-boundary suffix match first: never depends on the public suffix list being current.
		for (String domain : DOMAINS) {
			if (normalized.equals(domain) || normalized.endsWith("." + domain)) {
				return Optional.of(domain);
			}
		}
		return registrableDomains(normalized).stream().filter(AssistedSiteDenylist::isBlockedRegistrable).sorted().findFirst();
	}

	/** Throws {@link AssistedSiteBlockedException} if the URI's host is an assisted-only site. */
	public static void requireAllowed(URI uri) {
		if (isAssisted(uri)) {
			throw new AssistedSiteBlockedException(uri.getHost(), uri);
		}
	}

	private static boolean isBlockedRegistrable(String registrable) {
		return DOMAINS.contains(registrable) || registrable.startsWith(INDEED_LABEL + ".");
	}

	/**
	 * The host's registrable domain per the full public suffix list ({@code topPrivateDomain}) and per ICANN
	 * registry suffixes only; both are checked so a private-suffix entry can never hide a listed domain.
	 */
	private static Set<String> registrableDomains(String host) {
		if (!InternetDomainName.isValid(host)) {
			return Set.of();
		}
		InternetDomainName name = InternetDomainName.from(host);
		Set<String> candidates = new HashSet<>();
		if (name.isUnderPublicSuffix()) {
			candidates.add(name.topPrivateDomain().toString());
		}
		if (name.isUnderRegistrySuffix()) {
			candidates.add(name.topDomainUnderRegistrySuffix().toString());
		}
		return candidates;
	}

	private static String normalize(String host) {
		String h = host.trim().toLowerCase(Locale.ROOT);
		if (h.startsWith("[") && h.endsWith("]")) {
			return h;
		}
		while (h.endsWith(".")) {
			h = h.substring(0, h.length() - 1);
		}
		try {
			return IDN.toASCII(h, IDN.ALLOW_UNASSIGNED).toLowerCase(Locale.ROOT);
		}
		catch (IllegalArgumentException ex) {
			return h;
		}
	}

	private static boolean isIpLiteral(String host) {
		return host.startsWith("[") || InetAddresses.isInetAddress(host);
	}

}
