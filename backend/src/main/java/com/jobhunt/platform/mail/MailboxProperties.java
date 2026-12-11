package com.jobhunt.platform.mail;

import java.time.Duration;
import java.util.List;
import java.util.Locale;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code jobhunt.mailbox} (AD-8): where the job-alert emails are read from.
 * @param enabled whether the mailbox is read at all ({@code local} only); off, nothing connects
 * @param host the IMAP server, reached over TLS
 * @param port its IMAPS port
 * @param folder the one folder (Gmail label) opened, read-only
 * @param lookback how far back, by received time, messages are searched
 * @param allowedSenderDomains sender domains whose mail is read; each also allows its subdomains
 * @param username the Gmail address, from {@code IMAP_USERNAME}; blank means not set up
 * @param password the Gmail app password, from {@code IMAP_APP_PASSWORD}; blank means not set up
 */
@ConfigurationProperties("jobhunt.mailbox")
public record MailboxProperties(@DefaultValue("false") boolean enabled, @DefaultValue("imap.gmail.com") String host,
		@DefaultValue("993") int port, @DefaultValue("JobAlerts") String folder, @DefaultValue("3d") Duration lookback,
		@DefaultValue({ "linkedin.com", "indeed.com", "naukri.com" }) List<String> allowedSenderDomains,
		String username, String password) {

	public MailboxProperties {
		if (host == null || host.isBlank()) {
			throw new IllegalArgumentException("jobhunt.mailbox.host must not be blank");
		}
		if (port <= 0 || port > 65_535) {
			throw new IllegalArgumentException("jobhunt.mailbox.port is not a port: " + port);
		}
		if (folder == null || folder.isBlank()) {
			throw new IllegalArgumentException("jobhunt.mailbox.folder must not be blank");
		}
		if (lookback == null || lookback.isNegative() || lookback.isZero()) {
			throw new IllegalArgumentException("jobhunt.mailbox.lookback must be positive");
		}
		allowedSenderDomains = allowedSenderDomains == null ? List.of()
				: allowedSenderDomains.stream()
					.map(domain -> domain.strip().toLowerCase(Locale.ROOT))
					.filter(domain -> !domain.isEmpty())
					.toList();
		username = username == null ? "" : username.strip();
		// An app password is shown in groups of four; Google accepts it with or without the spaces.
		password = password == null ? "" : password.replace(" ", "");
	}

	/** Whether both credentials are set. */
	public boolean credentialsSet() {
		return !username.isEmpty() && !password.isEmpty();
	}

	/** Whether the address's domain is an allowed sender domain or a subdomain of one. */
	public boolean allowedSender(String address) {
		if (address == null) {
			return false;
		}
		int at = address.lastIndexOf('@');
		if (at < 0) {
			return false;
		}
		String domain = address.substring(at + 1).strip().toLowerCase(Locale.ROOT);
		while (domain.endsWith(".")) {
			domain = domain.substring(0, domain.length() - 1);
		}
		String host = domain;
		return !host.isEmpty() && allowedSenderDomains.stream()
			.anyMatch(allowed -> host.equals(allowed) || host.endsWith("." + allowed));
	}

	@Override
	public String toString() {
		// Never print the address or the password.
		return "MailboxProperties[enabled=" + enabled + ", host=" + host + ", port=" + port + ", folder=" + folder
				+ ", lookback=" + lookback + ", allowedSenderDomains=" + allowedSenderDomains + ", credentialsSet="
				+ credentialsSet() + "]";
	}

}
