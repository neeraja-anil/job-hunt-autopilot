package com.jobhunt.archfixture;

import java.util.Properties;

import jakarta.mail.Session;

class UsesJakartaMail {

	Session session() {
		return Session.getInstance(new Properties());
	}

}
