package com.jobhunt.sourcing.source.alerts;

import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;

import com.jobhunt.platform.mail.MailboxMessage;
import com.jobhunt.sourcing.source.Fixtures;

/** Alert messages for tests: the sanitized fixtures, or a small LinkedIn digest in the real card layout. */
public final class AlertMessages {

	public static final String LINKEDIN_SENDER = "jobalerts-noreply@linkedin.com";

	public static final String NAUKRI_SENDER = "naukrialerts@naukri.com";

	public static final String INDEED_SENDER = "alert@indeed.com";

	private AlertMessages() {
	}

	/** A message whose HTML is the fixture {@code alerts/<fixture>}. */
	public static MailboxMessage fixture(String messageId, String from, Instant receivedAt, String fixture) {
		return new MailboxMessage(messageId, from, "Job alert", receivedAt, Fixtures.read("alerts/" + fixture), null);
	}

	/** A LinkedIn digest of {@code jobs}, each {@code {id, title, company, location}}, in LinkedIn's card layout. */
	public static MailboxMessage linkedIn(String messageId, Instant receivedAt, List<String[]> jobs) {
		String cards = jobs.stream().map(job -> """
				<tr><td class="pt-3" data-test-id="job-card"><table><tbody><tr>
				<td width="48"><a href="https://www.linkedin.com/comm/jobs/view/%1$s/?trackingId=abc%%3D%%3D&amp;refId=x&amp;trk=eml"><img alt="%3$s"></a></td>
				<td><a href="https://www.linkedin.com/comm/jobs/view/%1$s/?trackingId=abc%%3D%%3D&amp;refId=x&amp;trk=eml"><table><tbody>
				<tr><td><a href="https://www.linkedin.com/comm/jobs/view/%1$s/?trackingId=abc%%3D%%3D&amp;refId=x&amp;trk=eml" class="font-bold">%2$s</a></td></tr>
				<tr><td><p>%3$s &middot; %4$s</p></td></tr>
				<tr><td><p>Easy Apply</p></td></tr>
				</tbody></table></a></td></tr></tbody></table></td></tr>
				""".formatted(job[0], job[1], job[2], job[3])).collect(Collectors.joining());
		String html = """
				<html><body><table>
				<tr><td><a href="https://www.linkedin.com/comm/jobs/search-results/?keywords=java">Your job alert for java</a></td></tr>
				%s
				<tr><td><a href="https://www.linkedin.com/comm/jobs/alerts?x=1">Manage alerts</a></td></tr>
				</table></body></html>""".formatted(cards);
		return new MailboxMessage(messageId, LINKEDIN_SENDER, "Java Developer at Acme", receivedAt, html, null);
	}

	/** An alert from {@code from} that links to no job. */
	public static MailboxMessage withoutJobs(String messageId, String from, Instant receivedAt) {
		return new MailboxMessage(messageId, from, "Your profile was viewed", receivedAt,
				"<p>Upgrade to Premium</p><a href=\"https://www.linkedin.com/premium\">Try it</a>", "Upgrade to Premium");
	}

}
