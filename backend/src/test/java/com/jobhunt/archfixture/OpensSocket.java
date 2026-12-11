package com.jobhunt.archfixture;

import java.io.IOException;
import java.net.Socket;

class OpensSocket {

	Socket open() throws IOException {
		return new Socket("example.com", 443);
	}

}
