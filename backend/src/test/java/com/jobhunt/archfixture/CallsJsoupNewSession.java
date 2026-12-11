package com.jobhunt.archfixture;

import org.jsoup.Connection;
import org.jsoup.Jsoup;

class CallsJsoupNewSession {

	Connection session() {
		return Jsoup.newSession();
	}

}
