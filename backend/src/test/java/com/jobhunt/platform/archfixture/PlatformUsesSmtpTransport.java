package com.jobhunt.platform.archfixture;

import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Transport;

/** Banned everywhere, including platform (AD-7). */
class PlatformUsesSmtpTransport {

	void send(Message message) throws MessagingException {
		Transport.send(message);
	}

}
