package com.jobhunt.archfixture;

import java.io.IOException;
import java.net.URI;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

class CallsJsoupParseUrl {

	Document fetch() throws IOException {
		return Jsoup.parse(URI.create("https://example.com").toURL(), 5_000);
	}

}
