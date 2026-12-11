package com.jobhunt.sourcing.source.alerts;

import java.util.Locale;
import java.util.Optional;

/** A site whose job-alert emails are read, with the sender domain its alerts come from (subdomains included). */
enum AlertSite {

	LINKEDIN("linkedin", "linkedin.com"), INDEED("indeed", "indeed.com"), NAUKRI("naukri", "naukri.com");

	private final String sourceName;

	private final String senderDomain;

	AlertSite(String sourceName, String senderDomain) {
		this.sourceName = sourceName;
		this.senderDomain = senderDomain;
	}

	/** The source name its postings are credited to (AD-2, AD-15). */
	String sourceName() {
		return sourceName;
	}

	/** The site that sent mail from this address; empty for any other sender. */
	static Optional<AlertSite> ofSender(String address) {
		if (address == null) {
			return Optional.empty();
		}
		int at = address.lastIndexOf('@');
		String domain = address.substring(at + 1).strip().toLowerCase(Locale.ROOT);
		while (domain.endsWith(".")) {
			domain = domain.substring(0, domain.length() - 1);
		}
		for (AlertSite site : values()) {
			if (domain.equals(site.senderDomain) || domain.endsWith("." + site.senderDomain)) {
				return Optional.of(site);
			}
		}
		return Optional.empty();
	}

}
