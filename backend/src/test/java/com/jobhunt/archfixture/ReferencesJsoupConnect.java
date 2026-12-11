package com.jobhunt.archfixture;

import java.util.function.Function;

import org.jsoup.Connection;
import org.jsoup.Jsoup;

class ReferencesJsoupConnect {

	Function<String, Connection> connector() {
		return Jsoup::connect;
	}

}
