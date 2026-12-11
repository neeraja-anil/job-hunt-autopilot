package com.jobhunt.platform.mail;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.mail.Address;
import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.FetchProfile;
import jakarta.mail.Folder;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.Store;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.search.ComparisonTerm;
import jakarta.mail.search.ReceivedDateTerm;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * {@link MailboxPort} over IMAP with TLS (AD-8): Gmail, the user's address and an app password, both from the
 * environment. Each call connects, opens only the configured folder (the {@code JobAlerts} label) {@code READ_ONLY},
 * searches the messages received within the lookback, keeps those from an allowlisted sender domain whose
 * {@code Message-ID} is not already processed, reads their HTML and plain-text parts, and disconnects. It never sets a
 * flag, moves, deletes or sends anything: the folder is opened with IMAP {@code EXAMINE}, bodies are fetched with
 * {@code BODY.PEEK}, and there is no SMTP provider on the classpath (AD-7).
 * <p>
 * Exists only when {@code jobhunt.mailbox.enabled} is true (the daily {@code local} profile). Nothing about a message
 * is logged beyond counts, and errors never carry the address or the password.
 */
@Component
@ConditionalOnBooleanProperty("jobhunt.mailbox.enabled")
@EnableConfigurationProperties(MailboxProperties.class)
public class ImapMailbox implements MailboxPort {

	static final String NOT_SET_UP = "Gmail is not set up: set IMAP_USERNAME and IMAP_APP_PASSWORD";

	static final String LOGIN_REFUSED = "Gmail refused the login: check IMAP_USERNAME and IMAP_APP_PASSWORD in .env"
			+ " (an app password from a Google account with 2-Step Verification, not the account password)";

	private static final String PROTOCOL = "imaps";

	private static final Logger log = LoggerFactory.getLogger(ImapMailbox.class);

	private final MailboxProperties properties;

	private final Clock clock;

	private final Map<String, String> sessionOverrides;

	@Autowired
	public ImapMailbox(MailboxProperties properties, Clock clock) {
		this(properties, clock, Map.of());
	}

	/** With extra session properties; tests use it to trust a local test server's certificate. */
	ImapMailbox(MailboxProperties properties, Clock clock, Map<String, String> sessionOverrides) {
		this.properties = Objects.requireNonNull(properties, "properties");
		this.clock = Objects.requireNonNull(clock, "clock");
		this.sessionOverrides = Map.copyOf(sessionOverrides);
	}

	@Override
	public List<MailboxMessage> fetchAlerts(Set<String> processedMessageIds) {
		Objects.requireNonNull(processedMessageIds, "processedMessageIds");
		if (!properties.credentialsSet()) {
			throw new MailboxException(NOT_SET_UP);
		}
		Instant since = clock.instant().minus(properties.lookback());
		Store store = null;
		Folder folder = null;
		try {
			store = session().getStore(PROTOCOL);
			store.connect(properties.host(), properties.port(), properties.username(), properties.password());
			folder = store.getFolder(properties.folder());
			if (!folder.exists()) {
				throw new MailboxException("The Gmail label " + properties.folder()
						+ " does not exist: create it, with a filter for the job-alert senders (see README)");
			}
			folder.open(Folder.READ_ONLY);
			List<MailboxMessage> alerts = read(folder, since, processedMessageIds);
			log.info("Mailbox: {} new alert message(s) in {}", alerts.size(), properties.folder());
			return alerts;
		}
		catch (AuthenticationFailedException ex) {
			throw new MailboxException(LOGIN_REFUSED);
		}
		catch (MessagingException ex) {
			throw new MailboxException("Reading Gmail over IMAP failed (" + properties.host() + ":" + properties.port()
					+ "): " + safe(ex));
		}
		finally {
			close(folder, store);
		}
	}

	private List<MailboxMessage> read(Folder folder, Instant since, Set<String> processed) throws MessagingException {
		// IMAP SINCE compares dates only, in the server's time zone: search from a day earlier; the exact cut is below.
		Message[] found = folder.search(
				new ReceivedDateTerm(ComparisonTerm.GE, Date.from(since.minus(Duration.ofDays(1)))));
		FetchProfile profile = new FetchProfile();
		profile.add(FetchProfile.Item.ENVELOPE);
		profile.add("Message-ID");
		folder.fetch(found, profile);
		List<MailboxMessage> alerts = new ArrayList<>();
		int otherSenders = 0;
		for (Message message : found) {
			Instant receivedAt = receivedAt(message);
			if (receivedAt == null || receivedAt.isBefore(since)) {
				continue;
			}
			String from = sender(message);
			if (!properties.allowedSender(from)) {
				otherSenders++;
				continue;
			}
			String messageId = messageId(message);
			if (messageId == null) {
				log.warn("Mailbox: an alert message has no Message-ID; it is skipped");
				continue;
			}
			if (processed.contains(messageId)) {
				continue;
			}
			Bodies bodies = new Bodies();
			try {
				bodies.collect(message);
			}
			catch (IOException | MessagingException | RuntimeException ex) {
				// One unreadable message must not fail the others: it is returned with no body, so it is consumed
				// as unparseable.
				log.warn("Mailbox: an alert message's body could not be read ({}); it is returned without one",
						ex.getClass().getSimpleName());
				bodies = new Bodies();
			}
			alerts.add(new MailboxMessage(messageId, from, subject(message), receivedAt, bodies.html, bodies.text));
		}
		if (otherSenders > 0) {
			log.info("Mailbox: {} message(s) in {} from senders not on the allowlist were ignored", otherSenders,
					properties.folder());
		}
		alerts.sort(Comparator.comparing(MailboxMessage::receivedAt));
		return alerts;
	}

	private Session session() {
		Properties props = new Properties();
		String prefix = "mail." + PROTOCOL + ".";
		props.setProperty("mail.store.protocol", PROTOCOL);
		props.setProperty(prefix + "host", properties.host());
		props.setProperty(prefix + "port", Integer.toString(properties.port()));
		props.setProperty(prefix + "ssl.enable", "true");
		props.setProperty(prefix + "ssl.checkserveridentity", "true");
		props.setProperty(prefix + "connectiontimeout", "15000");
		props.setProperty(prefix + "timeout", "60000");
		props.setProperty(prefix + "writetimeout", "15000");
		// Fetch bodies with BODY.PEEK: reading never marks a message as seen, even if the folder were writable.
		props.setProperty(prefix + "peek", "true");
		sessionOverrides.forEach(props::setProperty);
		Session session = Session.getInstance(props);
		session.setDebug(false);
		return session;
	}

	private static Instant receivedAt(Message message) throws MessagingException {
		Date received = message.getReceivedDate();
		if (received == null) {
			received = message.getSentDate();
		}
		return received == null ? null : received.toInstant();
	}

	private static String subject(Message message) {
		try {
			return message.getSubject();
		}
		catch (MessagingException | RuntimeException ex) {
			return null;
		}
	}

	private static String sender(Message message) throws MessagingException {
		Address[] from = message.getFrom();
		if (from == null || from.length == 0 || !(from[0] instanceof InternetAddress address)) {
			return null;
		}
		return address.getAddress();
	}

	private static String messageId(Message message) throws MessagingException {
		String[] values = message.getHeader("Message-ID");
		if (values == null || values.length == 0 || values[0] == null || values[0].isBlank()) {
			return null;
		}
		return values[0].strip();
	}

	/** The exception's message, without the configured address. */
	private String safe(MessagingException ex) {
		String message = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
		return properties.username().isEmpty() ? message
				: message.replaceAll("(?i)" + Pattern.quote(properties.username()),
						Matcher.quoteReplacement("[IMAP_USERNAME]"));
	}

	private static void close(Folder folder, Store store) {
		try {
			if (folder != null && folder.isOpen()) {
				folder.close(false);
			}
		}
		catch (MessagingException | RuntimeException ex) {
			log.debug("Mailbox: closing the folder failed", ex);
		}
		try {
			if (store != null) {
				store.close();
			}
		}
		catch (MessagingException | RuntimeException ex) {
			log.debug("Mailbox: closing the connection failed", ex);
		}
	}

	/** The first HTML part and the first plain-text part, attachments left out. */
	private static final class Bodies {

		private String html;

		private String text;

		void collect(Part part) throws MessagingException, IOException {
			if (Part.ATTACHMENT.equalsIgnoreCase(part.getDisposition())) {
				return;
			}
			if (part.isMimeType("multipart/*")) {
				if (part.getContent() instanceof Multipart multipart) {
					for (int i = 0; i < multipart.getCount(); i++) {
						collect(multipart.getBodyPart(i));
					}
				}
			}
			else if (html == null && part.isMimeType("text/html")) {
				html = textOf(part);
			}
			else if (text == null && part.isMimeType("text/plain")) {
				text = textOf(part);
			}
		}

		private static String textOf(Part part) throws MessagingException, IOException {
			try {
				return part.getContent() instanceof String string ? string : null;
			}
			catch (java.io.UnsupportedEncodingException ex) {
				// An unknown charset: that part is left out.
				return null;
			}
		}

	}

}
