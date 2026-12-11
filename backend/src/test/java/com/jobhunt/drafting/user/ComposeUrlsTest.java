package com.jobhunt.drafting.user;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

/** Gmail compose URLs: encoding and the 1,800-character body limit (story 11, "Open in Gmail", "Long body"). */
class ComposeUrlsTest {

	@Test
	void encodesEachValueAsUtf8WithSpacesAndLineBreaksPercentEncoded() {
		ComposeUrls.Link link = ComposeUrls.of("hr@x.com", "Java Developer at A&B: 3+ yrs",
				"Hi Anu,\n\nI'm based in Kochi — thanks?");

		assertThat(link.copyBody()).isFalse();
		assertThat(link.url()).startsWith("https://mail.google.com/mail/?view=cm&fs=1&to=hr%40x.com&su=Java%20Developer"
				+ "%20at%20A%26B%3A%203%2B%20yrs&body=Hi%20Anu%2C%0A%0AI%27m%20based%20in%20Kochi%20%E2%80%94%20thanks%3F");
		Map<String, String> query = query(link.url());
		assertThat(query).containsEntry("view", "cm").containsEntry("fs", "1").containsEntry("to", "hr@x.com")
			.containsEntry("su", "Java Developer at A&B: 3+ yrs")
			.containsEntry("body", "Hi Anu,\n\nI'm based in Kochi — thanks?");
	}

	@Test
	void aBodyWhoseEncodingIsOver1800CharactersIsLeftOut() {
		String fits = "a".repeat(1_800);
		String over = "a".repeat(1_799) + " ";

		assertThat(ComposeUrls.of("hr@x.com", "S", fits).copyBody()).isFalse();
		assertThat(ComposeUrls.of("hr@x.com", "S", fits).url()).endsWith("&body=" + fits);
		ComposeUrls.Link long_ = ComposeUrls.of("hr@x.com", "S", over);
		assertThat(long_.copyBody()).as("the space encodes as %20: 1,802 characters").isTrue();
		assertThat(long_.url()).isEqualTo("https://mail.google.com/mail/?view=cm&fs=1&to=hr%40x.com&su=S");
	}

	@Test
	void withNoRecipientTheUrlLeavesToOut() {
		assertThat(ComposeUrls.of(null, "S", "B").url()).isEqualTo("https://mail.google.com/mail/?view=cm&fs=1&su=S&body=B");
	}

	private static Map<String, String> query(String url) {
		return Arrays.stream(URI.create(url).getRawQuery().split("&"))
			.map(pair -> pair.split("=", 2))
			.collect(Collectors.toMap(pair -> pair[0], pair -> URLDecoder.decode(pair[1], StandardCharsets.UTF_8)));
	}

}
