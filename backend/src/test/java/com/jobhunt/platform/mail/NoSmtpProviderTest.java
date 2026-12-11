package com.jobhunt.platform.mail;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Only Angus Mail's IMAP provider is on the classpath (AD-7): no SMTP transport can be loaded, even through the
 * provider registry. The test classpath holds the main one plus test libraries, so this holds for the app too.
 */
class NoSmtpProviderTest {

	@ParameterizedTest
	@ValueSource(strings = { "org.eclipse.angus.mail.smtp.SMTPTransport", "org.eclipse.angus.mail.smtp.SMTPSSLTransport",
			"com.sun.mail.smtp.SMTPTransport" })
	void noSmtpTransportCanBeLoaded(String className) {
		assertThatThrownBy(() -> Class.forName(className)).isInstanceOf(ClassNotFoundException.class);
	}

	@ParameterizedTest
	@ValueSource(strings = { "smtp", "smtps" })
	void theMailSessionHasNoSmtpProvider(String protocol) {
		jakarta.mail.Session session = jakarta.mail.Session.getInstance(new java.util.Properties());
		assertThatThrownBy(() -> session.getTransport(protocol)).isInstanceOf(jakarta.mail.NoSuchProviderException.class);
	}

}
