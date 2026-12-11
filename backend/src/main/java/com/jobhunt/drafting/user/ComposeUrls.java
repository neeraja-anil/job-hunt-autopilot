package com.jobhunt.drafting.user;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

import com.jobhunt.drafting.DraftCompose;

/**
 * Gmail compose URLs (AD-7): {@code https://mail.google.com/mail/?view=cm&fs=1&to=<email>&su=<subject>&body=<body>},
 * each value percent-encoded as UTF-8 (a space as {@code %20}, a line break as {@code %0A}). When the encoded body is
 * longer than {@value DraftCompose#MAX_ENCODED_BODY} characters it is left out, and the user pastes it instead.
 */
public final class ComposeUrls {

	public static final String BASE = "https://mail.google.com/mail/?view=cm&fs=1";

	private ComposeUrls() {
	}

	/**
	 * @param to the recipient; {@code null} leaves {@code to} out, for the user to fill in
	 * @return the URL and whether the body was left out
	 */
	public static Link of(String to, String subject, String body) {
		String encodedBody = encode(body.replace("\r\n", "\n"));
		boolean copyBody = encodedBody.length() > DraftCompose.MAX_ENCODED_BODY;
		String url = BASE + (to == null ? "" : "&to=" + encode(to)) + "&su=" + encode(subject)
				+ (copyBody ? "" : "&body=" + encodedBody);
		return new Link(url, copyBody);
	}

	static String encode(String value) {
		return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
	}

	public record Link(String url, boolean copyBody) {
	}

}
