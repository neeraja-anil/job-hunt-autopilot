package com.jobhunt.archfixture;

import org.jsoup.Connection;
import org.jsoup.Jsoup;

class CallsJsoupConnect {

	Connection connect() {
		return Jsoup.connect("https://example.com");
	}

}
