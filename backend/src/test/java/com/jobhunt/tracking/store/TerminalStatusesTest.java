package com.jobhunt.tracking.store;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.jobhunt.tracking.ApplicationStatus;
import org.junit.jupiter.api.Test;

/**
 * The terminal statuses are named in four places that must agree: {@link ApplicationStatus#terminal()}, the V10
 * one-open-application partial unique index, the V12 one-open-application-per-draft index, and the store's SQL
 * ({@code forPosting}, {@code hasOpen}, {@code openForDraft}).
 */
class TerminalStatusesTest {

	private static final Pattern QUOTED = Pattern.compile("'([A-Z_]+)'");

	@Test
	void theEnumTheIndexAndTheStoreNameTheSameTerminalStatuses() throws IOException {
		Set<String> fromEnum = Arrays.stream(ApplicationStatus.values())
			.filter(ApplicationStatus::terminal)
			.map(Enum::name)
			.collect(Collectors.toSet());

		Matcher index = Pattern
			.compile("create unique index tracking_application_one_open_per_posting[^;]*status not in \\(([^)]*)\\)")
			.matcher(migration("V10__tracking_applications.sql"));
		assertThat(index.find()).as("the V10 partial index predicate").isTrue();

		assertThat(quoted(index.group(1))).isEqualTo(fromEnum);
		assertThat(quoted(ApplicationStore.TERMINAL_SQL)).isEqualTo(fromEnum);

		Matcher draftIndex = Pattern
			.compile("create unique index tracking_application_one_open_per_draft[^;]*status not in \\(([^)]*)\\)")
			.matcher(migration("V12__drafting_drafts.sql"));
		assertThat(draftIndex.find()).as("the V12 one-open-application-per-draft predicate").isTrue();
		assertThat(quoted(draftIndex.group(1))).isEqualTo(fromEnum);
	}

	@Test
	void theEnumTheStoreAndTheV14IndexNameTheSameStatusesAwaitingAReply() throws IOException {
		Set<String> fromEnum = Arrays.stream(ApplicationStatus.values())
			.filter(ApplicationStatus::awaitingReply)
			.map(Enum::name)
			.collect(Collectors.toSet());

		assertThat(fromEnum).containsExactlyInAnyOrder("APPLIED", "REFERRAL_REQUESTED", "REFERRED");
		assertThat(quoted(ApplicationStore.AWAITING_SQL)).isEqualTo(fromEnum);
		Matcher index = Pattern
			.compile("create index tracking_application_awaiting_reply[^;]*status in \\(([^)]*)\\)")
			.matcher(migration("V14__tracking_replies.sql"));
		assertThat(index.find()).as("the V14 awaiting-reply index predicate").isTrue();
		assertThat(quoted(index.group(1))).isEqualTo(fromEnum);
	}

	private static Set<String> quoted(String sql) {
		return QUOTED.matcher(sql).results().map(match -> match.group(1)).collect(Collectors.toSet());
	}

	private static String migration(String file) throws IOException {
		try (InputStream in = TerminalStatusesTest.class.getResourceAsStream("/db/migration/" + file)) {
			assertThat(in).as(file + " on the classpath").isNotNull();
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

}
