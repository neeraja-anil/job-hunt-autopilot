package com.jobhunt.archfixture;

import java.io.IOException;
import java.net.URI;

class CallsUrlGetContent {

	Object fetch() throws IOException {
		return URI.create("https://example.com").toURL().getContent();
	}

}
