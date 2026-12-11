package com.jobhunt.sourcing.source.alerts;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.jobhunt.platform.mail.MailboxException;
import com.jobhunt.platform.mail.MailboxMessage;
import com.jobhunt.platform.mail.MailboxPort;
import com.jobhunt.sourcing.DateSemantic;
import com.jobhunt.sourcing.WorkMode;
import com.jobhunt.sourcing.source.ConsumedMessage;
import com.jobhunt.sourcing.source.FetchBatch;
import com.jobhunt.sourcing.source.FetchContext;
import com.jobhunt.sourcing.source.JobSource;
import com.jobhunt.sourcing.source.NormalizedPosting;
import com.jobhunt.sourcing.source.SourceFetchException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.stereotype.Component;

/**
 * The {@value #NAME} source (CAP-14, AD-2, AD-8): LinkedIn, Indeed and Naukri jobs that reach the user only as alert
 * emails. Reads the alert messages not yet consumed ({@link FetchContext#consumedMessageIds()}) through
 * {@link MailboxPort}, parses each with its site's parser, and returns preliminary postings credited to that site
 * ({@code linkedin}, {@code indeed}, {@code naukri}) with the site's job URL: title, company and location as the email
 * shows them, no description, {@code posted_at} the email's received time ({@link DateSemantic#PUBLISHED}), and work
 * mode {@link WorkMode#HYBRID} or {@link WorkMode#REMOTE} only when the location says so (hybrid first) (otherwise
 * {@link WorkMode#UNKNOWN}).
 * <p>
 * Every message read is returned as consumed, with the number of jobs found in it; one in which no job was recognized
 * is consumed with 0 and counted as skipped. A message from a sender that is not one of the three sites is neither
 * read nor consumed. A job that appears in several emails is returned once. No link in an email is ever followed: this
 * source makes no HTTP request at all (AD-9).
 * <p>
 * Exists only when {@code jobhunt.mailbox.enabled} is true; a mailbox failure (not set up, login refused…) fails the
 * source with the mailbox's message.
 */
@Component
@ConditionalOnBooleanProperty("jobhunt.mailbox.enabled")
public class AlertJobSource implements JobSource {

	public static final String NAME = "alerts";

	private static final Logger log = LoggerFactory.getLogger(AlertJobSource.class);

	private static final Pattern REMOTE = Pattern.compile("(?i)\\bremote\\b");

	private static final Pattern HYBRID = Pattern.compile("(?i)\\bhybrid\\b");

	private final MailboxPort mailbox;

	private final Map<AlertSite, AlertParser> parsers = new EnumMap<>(AlertSite.class);

	public AlertJobSource(MailboxPort mailbox) {
		this.mailbox = mailbox;
		parsers.put(AlertSite.LINKEDIN, new LinkedInAlertParser());
		parsers.put(AlertSite.INDEED, new IndeedAlertParser());
		parsers.put(AlertSite.NAUKRI, new NaukriAlertParser());
	}

	/** The source names its postings are credited to, one per alert site (AD-15); a Run names them all {@value #NAME}. */
	public static Set<String> creditNames() {
		return Arrays.stream(AlertSite.values())
			.map(AlertSite::sourceName)
			.collect(Collectors.toUnmodifiableSet());
	}

	@Override
	public String name() {
		return NAME;
	}

	@Override
	public boolean feedsWatchList() {
		return true;
	}

	@Override
	public FetchBatch fetch(FetchContext context) {
		List<MailboxMessage> messages;
		try {
			messages = mailbox.fetchAlerts(context.consumedMessageIds());
		}
		catch (MailboxException ex) {
			throw new SourceFetchException(ex.getMessage(), ex);
		}
		List<NormalizedPosting> postings = new ArrayList<>();
		List<ConsumedMessage> consumed = new ArrayList<>();
		Set<String> jobKeys = new HashSet<>();
		Set<String> messageIds = new HashSet<>();
		int skipped = 0;
		for (MailboxMessage message : messages) {
			Optional<AlertSite> site = AlertSite.ofSender(message.from());
			if (site.isEmpty() || message.messageId() == null || message.messageId().isBlank()
					|| context.consumedMessageIds().contains(message.messageId())
					|| !messageIds.add(message.messageId())) {
				continue;
			}
			ParsedAlert parsed = parse(site.get(), message);
			// Job links whose fields could not be read are skipped one by one; an email with none at all counts once.
			skipped += parsed.jobs().isEmpty() && parsed.skipped() == 0 ? 1 : parsed.skipped();
			for (AlertJob job : parsed.jobs()) {
				if (jobKeys.add(site.get().sourceName() + "\n" + job.externalId())) {
					postings.add(posting(site.get(), job, message));
				}
			}
			consumed.add(new ConsumedMessage(message.messageId(), site.get().sourceName(), message.receivedAt(),
					parsed.jobs().size()));
		}
		log.info("Alerts: {} email(s) read, {} job(s) found, {} skipped", consumed.size(), postings.size(), skipped);
		return new FetchBatch(postings, skipped, consumed);
	}

	/** The message's jobs; a parser failure counts as no job recognized, so the message is consumed as unparseable. */
	private ParsedAlert parse(AlertSite site, MailboxMessage message) {
		try {
			return parsers.get(site).parse(message.htmlBody(), message.textBody());
		}
		catch (RuntimeException ex) {
			log.warn("Alerts: a {} alert could not be parsed ({}); it is consumed with no job", site.sourceName(),
					ex.getClass().getSimpleName());
			return ParsedAlert.NONE;
		}
	}

	private static NormalizedPosting posting(AlertSite site, AlertJob job, MailboxMessage message) {
		return new NormalizedPosting(site.sourceName(), job.externalId(), job.url(), job.url(), job.company(),
				job.title(), workMode(job.location()), job.location(), List.of(), message.receivedAt(),
				DateSemantic.PUBLISHED, null, null, List.of());
	}

	static WorkMode workMode(String location) {
		String text = location == null ? "" : location.toLowerCase(Locale.ROOT);
		// "Hybrid remote in Bengaluru" is hybrid.
		if (HYBRID.matcher(text).find()) {
			return WorkMode.HYBRID;
		}
		if (REMOTE.matcher(text).find()) {
			return WorkMode.REMOTE;
		}
		return WorkMode.UNKNOWN;
	}

}
