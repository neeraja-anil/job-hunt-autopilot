package com.jobhunt.platform.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

import com.icegreen.greenmail.store.MailFolder;
import com.icegreen.greenmail.store.StoredMessage;
import com.icegreen.greenmail.user.GreenMailUser;
import com.icegreen.greenmail.util.GreenMail;
import com.icegreen.greenmail.util.ServerSetupTest;
import jakarta.mail.Flags;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * {@link ImapMailbox} against GreenMail's in-memory IMAPS server (AD-8): only the {@code JobAlerts} folder, read-only
 * (flags unchanged), allowlisted senders, the lookback, the {@code Message-ID} skip, and its errors. The client trusts
 * GreenMail's self-signed certificate through a test-only session property; the real adapter keeps the JDK's trust.
 */
class ImapMailboxTest {

	private static final Instant NOW = Instant.parse("2026-11-22T02:30:00Z");

	private static final String USER = "user@example.com";

	private static final String PASSWORD = "abcd efgh ijkl mnop";

	private static final String FOLDER = "JobAlerts";

	private GreenMail greenMail;

	private GreenMailUser user;

	@BeforeEach
	void start() {
		greenMail = new GreenMail(ServerSetupTest.IMAPS.dynamicPort());
		greenMail.start();
		user = greenMail.setUser(USER, USER, PASSWORD.replace(" ", ""));
	}

	@AfterEach
	void stop() {
		greenMail.stop();
	}

	@Test
	void readsOnlyTheLabelsAllowlistedRecentUnprocessedMessagesOldestFirstAndChangesNoFlag() throws Exception {
		MailFolder alerts = folder(FOLDER);
		append(alerts, "<li-2@linkedin.com>", "jobalerts-noreply@linkedin.com", NOW.minus(Duration.ofHours(1)));
		append(alerts, "<li-1@linkedin.com>", "jobalerts-noreply@linkedin.com", NOW.minus(Duration.ofDays(2)));
		append(alerts, "<in-1@indeed.com>", "alert@jobalert.indeed.com", NOW.minus(Duration.ofHours(5)));
		append(alerts, "<old@linkedin.com>", "jobalerts-noreply@linkedin.com", NOW.minus(Duration.ofDays(3).plusHours(1)));
		append(alerts, "<other@example.com>", "jobs@example.com", NOW.minus(Duration.ofHours(2)));
		append(alerts, "<spoof@evil.example>", "jobs@linkedin.com.evil.example", NOW.minus(Duration.ofHours(2)));
		append(alerts, "<done@naukri.com>", "naukrialerts@naukri.com", NOW.minus(Duration.ofHours(3)));
		append(greenMail.getManagers().getImapHostManager().getInbox(user), "<inbox@linkedin.com>",
				"jobalerts-noreply@linkedin.com", NOW.minus(Duration.ofHours(1)));
		append(folder("Other"), "<other-folder@linkedin.com>", "jobalerts-noreply@linkedin.com",
				NOW.minus(Duration.ofHours(1)));

		List<MailboxMessage> messages = mailbox(PASSWORD).fetchAlerts(Set.of("<done@naukri.com>"));

		assertThat(messages).extracting(MailboxMessage::messageId, MailboxMessage::from, MailboxMessage::receivedAt)
			.containsExactly(
					tuple("<li-1@linkedin.com>", "jobalerts-noreply@linkedin.com", NOW.minus(Duration.ofDays(2))),
					tuple("<in-1@indeed.com>", "alert@jobalert.indeed.com", NOW.minus(Duration.ofHours(5))),
					tuple("<li-2@linkedin.com>", "jobalerts-noreply@linkedin.com", NOW.minus(Duration.ofHours(1))));
		MailboxMessage first = messages.getFirst();
		assertThat(first.subject()).isEqualTo("Job alert <li-1@linkedin.com>");
		assertThat(first.htmlBody()).contains("<a href=\"https://www.linkedin.com/comm/jobs/view/4012345678/");
		assertThat(first.textBody()).contains("View job: https://www.linkedin.com/comm/jobs/view/4012345678/");

		// Read-only: every message is still unseen, nothing was moved or deleted.
		assertThat(alerts.getMessages()).hasSize(7)
			.allSatisfy(message -> assertThat(message.getFlags().contains(Flags.Flag.SEEN)).isFalse())
			.allSatisfy(message -> assertThat(message.getFlags().contains(Flags.Flag.DELETED)).isFalse());
		assertThat(greenMail.getManagers().getImapHostManager().getInbox(user).getMessages())
			.extracting(StoredMessage::getFlags)
			.allSatisfy(flags -> assertThat(flags.contains(Flags.Flag.SEEN)).isFalse());
	}

	@Test
	void aMessageWithAnAttachmentGivesOnlyItsBodies() throws Exception {
		MimeMessage message = message("<att@linkedin.com>", "jobalerts-noreply@linkedin.com");
		MimeMultipart mixed = new MimeMultipart("mixed");
		MimeBodyPart body = new MimeBodyPart();
		body.setContent(alternative());
		mixed.addBodyPart(body);
		MimeBodyPart attachment = new MimeBodyPart();
		attachment.setText("<html>not the body</html>", "UTF-8", "html");
		attachment.setDisposition(MimeBodyPart.ATTACHMENT);
		mixed.addBodyPart(attachment);
		message.setContent(mixed);
		folder(FOLDER).appendMessage(message, new Flags(), Date.from(NOW.minus(Duration.ofHours(1))));

		MailboxMessage read = mailbox(PASSWORD).fetchAlerts(Set.of()).getFirst();

		assertThat(read.htmlBody()).contains("jobs/view/4012345678").doesNotContain("not the body");
		assertThat(read.textBody()).contains("View job");
	}

	@Test
	void aMessageWhoseBodyCannotBeReadIsReturnedWithoutOneAndTheOthersAreRead() throws Exception {
		MailFolder alerts = folder(FOLDER);
		String raw = """
				Message-ID: <broken@linkedin.com>
				From: jobalerts-noreply@linkedin.com
				To: user@example.com
				Subject: Broken
				MIME-Version: 1.0
				Content-Type: multipart/alternative; boundary="missing"

				no boundary line at all
				""".replace("\n", "\r\n");
		MimeMessage broken = new MimeMessage(Session.getInstance(new Properties()),
				new java.io.ByteArrayInputStream(raw.getBytes(java.nio.charset.StandardCharsets.US_ASCII)));
		alerts.appendMessage(broken, new Flags(), Date.from(NOW.minus(Duration.ofHours(2))));
		append(alerts, "<ok@linkedin.com>", "jobalerts-noreply@linkedin.com", NOW.minus(Duration.ofHours(1)));

		List<MailboxMessage> messages = mailbox(PASSWORD).fetchAlerts(Set.of());

		assertThat(messages).extracting(MailboxMessage::messageId, MailboxMessage::htmlBody, MailboxMessage::textBody)
			.first()
			.isEqualTo(tuple("<broken@linkedin.com>", null, null));
		assertThat(messages.get(1).messageId()).isEqualTo("<ok@linkedin.com>");
		assertThat(messages.get(1).htmlBody()).contains("jobs/view/4012345678");
	}

	@Test
	void aWrongPasswordNamesTheEnvFileWithoutTheAddress() throws Exception {
		folder(FOLDER);

		assertThatThrownBy(() -> mailbox("wrong-password").fetchAlerts(Set.of())).isInstanceOf(MailboxException.class)
			.hasMessage(ImapMailbox.LOGIN_REFUSED)
			.hasMessageContaining(".env")
			.message()
			.doesNotContain(USER)
			.doesNotContain("wrong-password");
	}

	@Test
	void missingCredentialsSayGmailIsNotSetUp() {
		assertThatThrownBy(() -> new ImapMailbox(properties("", ""), clock()).fetchAlerts(Set.of()))
			.isInstanceOf(MailboxException.class)
			.hasMessage("Gmail is not set up: set IMAP_USERNAME and IMAP_APP_PASSWORD");
		assertThatThrownBy(() -> new ImapMailbox(properties(USER, " "), clock()).fetchAlerts(Set.of()))
			.hasMessage("Gmail is not set up: set IMAP_USERNAME and IMAP_APP_PASSWORD");
	}

	@Test
	void aMissingLabelIsReported() {
		assertThatThrownBy(() -> mailbox(PASSWORD).fetchAlerts(Set.of())).isInstanceOf(MailboxException.class)
			.hasMessageContaining("The Gmail label JobAlerts does not exist");
	}

	@Test
	void anUnreachableServerIsReported() {
		int port = greenMail.getImaps().getPort();
		ImapMailbox mailbox = mailbox(PASSWORD);
		greenMail.stop();

		assertThatThrownBy(() -> mailbox.fetchAlerts(Set.of())).isInstanceOf(MailboxException.class)
			.hasMessageStartingWith("Reading Gmail over IMAP failed (127.0.0.1:" + port + ")");
		greenMail = new GreenMail(ServerSetupTest.IMAPS.dynamicPort());
		greenMail.start();
	}

	@Test
	void propertiesNeverPrintTheCredentials() {
		assertThat(properties(USER, PASSWORD).toString()).doesNotContain(USER)
			.doesNotContain("abcd")
			.contains("credentialsSet=true");
	}

	@Test
	void theSenderAllowlistIncludesSubdomainsOnly() {
		MailboxProperties properties = properties(USER, PASSWORD);

		assertThat(properties.allowedSender("jobalerts-noreply@linkedin.com")).isTrue();
		assertThat(properties.allowedSender("alert@jobalert.indeed.com")).isTrue();
		assertThat(properties.allowedSender("Naukri@NAUKRI.COM")).isTrue();
		assertThat(properties.allowedSender("a@notlinkedin.com")).isFalse();
		assertThat(properties.allowedSender("a@linkedin.com.evil.example")).isFalse();
		assertThat(properties.allowedSender("linkedin.com")).isFalse();
		assertThat(properties.allowedSender(null)).isFalse();
	}

	private ImapMailbox mailbox(String password) {
		return new ImapMailbox(properties(USER, password), clock(),
				Map.of("mail.imaps.ssl.trust", "*", "mail.imaps.ssl.checkserveridentity", "false"));
	}

	private MailboxProperties properties(String username, String password) {
		return new MailboxProperties(true, "127.0.0.1", greenMail.getImaps().getPort(), FOLDER, Duration.ofDays(3),
				List.of("linkedin.com", "indeed.com", "naukri.com"), username, password);
	}

	private static Clock clock() {
		return Clock.fixed(NOW, ZoneOffset.UTC);
	}

	private MailFolder folder(String name) throws Exception {
		return greenMail.getManagers().getImapHostManager().createMailbox(user, name);
	}

	private static void append(MailFolder folder, String messageId, String from, Instant received)
			throws MessagingException {
		MimeMessage message = message(messageId, from);
		message.setContent(alternative());
		folder.appendMessage(message, new Flags(), Date.from(received));
	}

	private static MimeMessage message(String messageId, String from) throws MessagingException {
		MimeMessage message = new FixedIdMessage(Session.getInstance(new Properties()), messageId);
		message.setFrom(new InternetAddress(from));
		message.setRecipient(Message.RecipientType.TO, new InternetAddress(USER));
		message.setSubject("Job alert " + messageId);
		return message;
	}

	private static MimeMultipart alternative() throws MessagingException {
		MimeMultipart alternative = new MimeMultipart("alternative");
		MimeBodyPart text = new MimeBodyPart();
		text.setText("Java Developer\nAcme Labs\nKochi\nView job: https://www.linkedin.com/comm/jobs/view/4012345678/?trk=x",
				"UTF-8");
		alternative.addBodyPart(text);
		MimeBodyPart html = new MimeBodyPart();
		html.setText("<a href=\"https://www.linkedin.com/comm/jobs/view/4012345678/?trk=x\">Java Developer</a>", "UTF-8",
				"html");
		alternative.addBodyPart(html);
		return alternative;
	}

	/** Keeps the given {@code Message-ID} when saved. */
	private static final class FixedIdMessage extends MimeMessage {

		private final String messageId;

		FixedIdMessage(Session session, String messageId) throws MessagingException {
			super(session);
			this.messageId = messageId;
			setHeader("Message-ID", messageId);
		}

		@Override
		protected void updateMessageID() throws MessagingException {
			setHeader("Message-ID", messageId);
		}

	}

}
