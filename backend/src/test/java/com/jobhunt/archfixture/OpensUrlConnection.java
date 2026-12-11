package com.jobhunt.archfixture;

import java.io.IOException;
import java.net.URI;
import java.net.URLConnection;

class OpensUrlConnection {

	URLConnection open() throws IOException {
		return URI.create("https://example.com").toURL().openConnection();
	}

}
