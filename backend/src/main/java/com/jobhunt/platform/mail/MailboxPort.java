package com.jobhunt.platform.mail;

import java.util.List;
import java.util.Set;

/**
 * Read-only access to job-alert emails (AD-8): only the {@code JobAlerts} label, opened read-only, and only mail
 * from allowlisted sender domains. {@link ImapMailbox} is the adapter (only when {@code jobhunt.mailbox.enabled}); tests
 * use an in-memory fake. The application never sends mail (AD-7).
 */
public interface MailboxPort {

	/**
	 * Returns alert messages not in {@code processedMessageIds}, oldest first.
	 * @throws MailboxException when the mailbox cannot be read (not set up, login refused, unreachable…)
	 */
	List<MailboxMessage> fetchAlerts(Set<String> processedMessageIds);

}
