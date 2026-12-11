package com.jobhunt.platform.archfixture;

import org.springframework.mail.MailSender;
import org.springframework.mail.SimpleMailMessage;

/** Banned everywhere, including platform (AD-7). */
class PlatformUsesSpringMail {

	void send(MailSender sender) {
		sender.send(new SimpleMailMessage());
	}

}
