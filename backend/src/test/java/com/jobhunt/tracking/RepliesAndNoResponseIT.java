package com.jobhunt.tracking;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import javax.sql.DataSource;

import com.jobhunt.TestcontainersConfiguration;
import com.jobhunt.contacts.ContactsTestConfig;
import com.jobhunt.pipeline.run.PipelineLock;
import com.jobhunt.platform.SettableClock;
import com.jobhunt.tracking.noresponse.NoResponseJob;
import com.jobhunt.tracking.noresponse.NoResponseLock;
import com.jobhunt.tracking.retention.ApplicationContactRetention;
import com.jobhunt.tracking.store.ApplicationRow;
import com.jobhunt.tracking.store.ApplicationStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Replies and the automatic No response (story 13, CAP-9), over HTTP against real Postgres with a settable platform
 * clock: Mark replied from every kind of status, marking again, Clear reply, the 400s, the Got reply filter and its
 * order; the 21-day No-response job's rule, its catch-up, its lock and its row locks; and that its SYSTEM row never
 * extends contact retention.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({ TestcontainersConfiguration.class, ContactsTestConfig.class })
class RepliesAndNoResponseIT {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	/** 2026-11-04 08:30 IST. */
	private static final Instant NOW = ContactsTestConfig.NOW;

	private final HttpClient client = HttpClient.newHttpClient();

	@LocalServerPort
	private int port;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private DataSource dataSource;

	@Autowired
	private SettableClock clock;

	@Autowired
	private NoResponseJob job;

	@Autowired
	private ApplicationContactRetention retention;

	@Autowired
	private ApplicationStore store;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@BeforeEach
	void startEmpty() {
		jdbc.execute("truncate pipeline_run cascade");
		jdbc.execute("truncate tracking_status_history, tracking_application, drafting_draft, drafting_referral_draft,"
				+ " contacts_referral_candidate, contacts_contact,"
				+ " contacts_posting_state, contacts_suppressed_value, scoring_score, sourcing_posting_contact,"
				+ " sourcing_posting_source, sourcing_posting");
		clock.set(NOW);
	}

	// Mark replied

	@Test
	void aReplyToAnAppliedApplicationMovesItToRepliedAndListsItInGotReply() throws Exception {
		UUID posting = posting();
		JsonNode application = created(send("POST", "/api/tracking/postings/" + posting + "/applications", null));
		Instant replyDay = NOW.plus(Duration.ofDays(1));
		clock.set(replyDay);

		JsonNode replied = reply(application, "{\"replyReceivedAt\": \"2026-11-05\", \"repliedBy\": \" Anu (TA) \"}");

		assertThat(replied.get("status").asString()).isEqualTo("REPLIED");
		assertThat(replied.get("replyReceivedAt").asString()).isEqualTo("2026-11-05");
		assertThat(replied.get("repliedBy").asString()).isEqualTo("Anu (TA)");
		assertThat(history(replied)).containsExactly("REPLIED USER 2026-11-05T08:30:00+05:30",
				"APPLIED USER 2026-11-04T08:30:00+05:30");
		assertThat(lastContactActivity(posting)).as("a reply is contact activity").isEqualTo(Timestamp.from(replyDay));
		JsonNode gotReply = tracker("reply=true").get("applications");
		assertThat(ids(gotReply)).containsExactly(id(application));
		assertThat(gotReply.get(0).get("replyReceivedAt").asString()).isEqualTo("2026-11-05");
		assertThat(gotReply.get(0).get("repliedBy").asString()).isEqualTo("Anu (TA)");
		assertThat(ids(tracker("reply=1").get("applications"))).as("the nav link's form").containsExactly(id(application));
	}

	@Test
	void referralRequestedAndReferredAlsoMoveToReplied() throws Exception {
		for (String status : List.of("REFERRAL_REQUESTED", "REFERRED")) {
			JsonNode replied = reply(add(status), "{\"repliedBy\": \"Ravi\"}");

			assertThat(replied.get("status").asString()).as(status).isEqualTo("REPLIED");
			assertThat(replied.get("replyReceivedAt").asString()).as("today when absent").isEqualTo("2026-11-04");
			assertThat(statuses(replied)).containsExactly("REPLIED USER", status + " USER");
		}
	}

	@Test
	void aReplyWhileInterviewingOrAtOfferOnlyRecordsTheReply() throws Exception {
		for (String status : List.of("INTERVIEWING", "OFFER", "REJECTED", "WITHDRAWN")) {
			JsonNode replied = reply(add(status, "2026-10-25"),
					"{\"replyReceivedAt\": \"2026-11-01\", \"repliedBy\": \"Anu\"}");

			assertThat(replied.get("status").asString()).as(status).isEqualTo(status);
			assertThat(replied.get("replyReceivedAt").asString()).isEqualTo("2026-11-01");
			assertThat(replied.get("repliedBy").asString()).isEqualTo("Anu");
			assertThat(statuses(replied)).as("no history row").containsExactly(status + " USER");
		}
	}

	@Test
	void aReplyOnALinkedInterviewingApplicationIsContactActivity() throws Exception {
		UUID posting = posting();
		JsonNode application = created(send("POST", "/api/tracking/applications", "{\"postingId\": \"" + posting
				+ "\", \"company\": \"Simelabs\", \"title\": \"Java Developer\", \"status\": \"INTERVIEWING\"}"));
		assertThat(lastContactActivity(posting)).isEqualTo(Timestamp.from(NOW));
		Instant later = NOW.plus(Duration.ofHours(5));
		clock.set(later);

		JsonNode replied = reply(application, "{\"repliedBy\": \"Anu\"}");

		assertThat(replied.get("status").asString()).isEqualTo("INTERVIEWING");
		assertThat(lastContactActivity(posting)).as("no history row, still activity").isEqualTo(Timestamp.from(later));
	}

	@Test
	void theReplyDateIsTheIstDateAtAnUtcEvening() throws Exception {
		JsonNode dated = add("APPLIED");
		JsonNode undated = add("APPLIED");
		// 20:00 UTC on 4 Nov is 01:30 IST on 5 Nov.
		clock.set(Instant.parse("2026-11-04T20:00:00Z"));

		assertThat(reply(dated, "{\"replyReceivedAt\": \"2026-11-05\", \"repliedBy\": \"Anu\"}")
			.get("replyReceivedAt")
			.asString()).as("accepted as today").isEqualTo("2026-11-05");
		assertThat(reply(undated, "{\"repliedBy\": \"Anu\"}").get("replyReceivedAt").asString())
			.as("the default").isEqualTo("2026-11-05");
		assertProblem(send("PUT", replyPath(dated), "{\"replyReceivedAt\": \"2026-11-06\", \"repliedBy\": \"Anu\"}"),
				400);
	}

	@Test
	void aReplyAfterNoResponseMovesItBackToReplied() throws Exception {
		JsonNode application = add("NO_RESPONSE");

		JsonNode replied = reply(application, "{\"repliedBy\": \"Anu\"}");

		assertThat(replied.get("status").asString()).isEqualTo("REPLIED");
		assertThat(statuses(replied)).containsExactly("REPLIED USER", "NO_RESPONSE USER");
	}

	@Test
	void aReplyAfterNoResponseIsRefusedWhenThePostingHasAnotherOpenApplication() throws Exception {
		UUID posting = posting();
		JsonNode first = created(send("POST", "/api/tracking/applications", "{\"postingId\": \"" + posting
				+ "\", \"company\": \"Simelabs\", \"title\": \"Java Developer\", \"status\": \"NO_RESPONSE\"}"));
		created(send("POST", "/api/tracking/applications", "{\"postingId\": \"" + posting
				+ "\", \"company\": \"Simelabs\", \"title\": \"Java Developer\", \"status\": \"APPLIED\"}"));

		assertProblem(send("PUT", replyPath(first), "{\"repliedBy\": \"Anu\"}"), 409);

		JsonNode unchanged = detail(first);
		assertThat(unchanged.get("status").asString()).isEqualTo("NO_RESPONSE");
		assertThat(unchanged.get("replyReceivedAt").isNull()).as("nothing changed").isTrue();
		assertThat(unchanged.get("history").size()).isOne();
	}

	@Test
	void markingAgainOverwritesTheReplyWithNoNewHistoryRow() throws Exception {
		JsonNode application = add("APPLIED", "2026-10-25");
		reply(application, "{\"replyReceivedAt\": \"2026-11-02\", \"repliedBy\": \"Anu\"}");

		JsonNode again = reply(application, "{\"replyReceivedAt\": \"2026-11-03\", \"repliedBy\": \"Ravi (HR)\"}");

		assertThat(again.get("status").asString()).isEqualTo("REPLIED");
		assertThat(again.get("replyReceivedAt").asString()).isEqualTo("2026-11-03");
		assertThat(again.get("repliedBy").asString()).isEqualTo("Ravi (HR)");
		assertThat(statuses(again)).containsExactly("REPLIED USER", "APPLIED USER");
	}

	@Test
	void aFutureDateADateBeforeApplyingOrNoOneNamedIsRefusedWith400() throws Exception {
		JsonNode application = add("APPLIED", "2026-10-25");
		String path = replyPath(application);

		HttpResponse<String> future = send("PUT", path, "{\"replyReceivedAt\": \"2026-11-05\", \"repliedBy\": \"Anu\"}");
		assertProblem(future, 400);
		assertThat(JSON.readTree(future.body()).get("detail").asString())
			.isEqualTo("Reply date cannot be in the future.");
		HttpResponse<String> missing = send("PUT", path, "{\"replyReceivedAt\": \"2026-11-04\"}");
		assertProblem(missing, 400);
		assertThat(JSON.readTree(missing.body()).get("detail").asString()).isEqualTo("Who replied is required.");
		HttpResponse<String> early = send("PUT", path,
				"{\"replyReceivedAt\": \"2026-10-24\", \"repliedBy\": \"Anu\"}");
		assertProblem(early, 400);
		assertThat(JSON.readTree(early.body()).get("detail").asString())
			.isEqualTo("Reply date cannot be before the date applied.");
		assertProblem(send("PUT", path, "{\"repliedBy\": \"   \"}"), 400);
		assertProblem(send("PUT", path, "{\"repliedBy\": \"" + "x".repeat(201) + "\"}"), 400);
		assertProblem(send("PUT", path, "{\"repliedBy\": \"" + "\uD83D\uDE00".repeat(201) + "\"}"), 400);
		assertProblem(send("PUT", path, "{\"repliedBy\": \"Anu\", \"replyReceivedAt\": \"5 Nov\"}"), 400);
		assertProblem(send("PUT", "/api/tracking/applications/" + UUID.randomUUID() + "/reply",
				"{\"repliedBy\": \"Anu\"}"), 404);

		JsonNode unchanged = detail(application);
		assertThat(unchanged.get("status").asString()).isEqualTo("APPLIED");
		assertThat(unchanged.get("replyReceivedAt").isNull()).isTrue();
		assertThat(unchanged.get("history").size()).isOne();
		assertThat(reply(application, "{\"repliedBy\": \"" + "x".repeat(200) + "\"}").get("repliedBy").asString())
			.as("200 characters is the limit")
			.hasSize(200);
		String emoji = "\uD83D\uDE00".repeat(200);
		assertThat(reply(application, "{\"replyReceivedAt\": \"2026-10-25\", \"repliedBy\": \"" + emoji + "\"}")
			.get("repliedBy")
			.asString()).as("counted in characters, not UTF-16 units").isEqualTo(emoji);
	}

	@Test
	void clearReplyRemovesBothFieldsAndKeepsTheStatusAndHistory() throws Exception {
		JsonNode application = add("APPLIED");
		reply(application, "{\"repliedBy\": \"Anu\"}");

		HttpResponse<String> cleared = send("DELETE", replyPath(application), null);

		assertThat(cleared.statusCode()).as(cleared.body()).isEqualTo(200);
		JsonNode after = JSON.readTree(cleared.body());
		assertThat(after.get("replyReceivedAt").isNull()).isTrue();
		assertThat(after.get("repliedBy").isNull()).isTrue();
		assertThat(after.get("status").asString()).isEqualTo("REPLIED");
		assertThat(after.get("history").size()).isEqualTo(2);
		JsonNode gotReply = tracker("reply=true").get("applications");
		assertThat(ids(gotReply)).as("still Replied, so still in Got reply").containsExactly(id(application));
		assertThat(gotReply.get(0).get("replyReceivedAt").isNull()).isTrue();
		assertThat(send("DELETE", replyPath(application), null).statusCode()).as("nothing to clear").isEqualTo(200);
		assertProblem(send("DELETE", "/api/tracking/applications/" + UUID.randomUUID() + "/reply", null), 404);
	}

	@Test
	void aRemovedApplicationsReplyAnswers404() throws Exception {
		JsonNode application = add("APPLIED");
		assertThat(send("DELETE", "/api/tracking/applications/" + id(application), null).statusCode()).isEqualTo(204);

		assertProblem(send("PUT", replyPath(application), "{\"repliedBy\": \"Anu\"}"), 404);
		assertProblem(send("DELETE", replyPath(application), null), 404);
	}

	@Test
	void removingAnApplicationClearsItsReply() throws Exception {
		JsonNode application = add("APPLIED");
		reply(application, "{\"repliedBy\": \"Anu (TA)\"}");

		assertThat(send("DELETE", "/api/tracking/applications/" + id(application), null).statusCode()).isEqualTo(204);

		assertThat(jdbc.queryForMap("select replied_by, reply_received_at from tracking_application where id = ?",
				UUID.fromString(id(application))))
			.containsEntry("replied_by", null)
			.containsEntry("reply_received_at", null);
	}

	@Test
	void retentionClearsTheReplyWithTheContactAfter90Days() throws Exception {
		clock.set(NOW.minus(Duration.ofDays(91)));
		JsonNode withContact = created(send("POST", "/api/tracking/applications", """
				{"company": "Acme", "title": "Java Developer", "status": "APPLIED", "contactName": "Anu"}"""));
		reply(withContact, "{\"repliedBy\": \"Anu (TA)\"}");
		JsonNode replyOnly = add("INTERVIEWING");
		reply(replyOnly, "{\"repliedBy\": \"Ravi\"}");
		clock.set(NOW);

		assertThat(retention.purge()).isEqualTo(2);

		JsonNode cleared = detail(withContact);
		assertThat(cleared.get("contactName").isNull()).isTrue();
		assertThat(cleared.get("repliedBy").isNull()).isTrue();
		assertThat(cleared.get("replyReceivedAt").isNull()).isTrue();
		assertThat(cleared.get("status").asString()).isEqualTo("REPLIED");
		JsonNode replyCleared = detail(replyOnly);
		assertThat(replyCleared.get("repliedBy").isNull()).isTrue();
		assertThat(replyCleared.get("replyReceivedAt").isNull()).isTrue();
		assertThat(replyCleared.get("contactsRemoved").asBoolean()).as("it had no contact").isFalse();
		assertThat(retention.purge()).isZero();
	}

	@Test
	void aReplyWithNoStatusChangeKeepsTheContactAnother90Days() throws Exception {
		clock.set(NOW.minus(Duration.ofDays(91)));
		JsonNode application = created(send("POST", "/api/tracking/applications", """
				{"company": "Acme", "title": "Java Developer", "status": "INTERVIEWING", "contactName": "Anu",
				 "contactEmail": "hr@acme.in"}"""));
		Instant replied = NOW.minus(Duration.ofDays(2));
		clock.set(replied);
		assertThat(reply(application, "{\"repliedBy\": \"Anu\"}").get("history").size()).as("no history row")
			.isOne();
		clock.set(NOW);

		assertThat(retention.purge()).as("91 days after the contact, 2 after the reply").isZero();
		assertThat(detail(application).get("contactEmail").asString()).isEqualTo("hr@acme.in");

		clock.set(replied.plus(Duration.ofDays(90)).plus(Duration.ofMinutes(1)));
		assertThat(retention.purge()).isOne();
		assertThat(detail(application).get("contactEmail").isNull()).isTrue();
		assertThat(detail(application).get("repliedBy").isNull()).isTrue();
	}

	@Test
	void clearingAReplyIsActivityToo() throws Exception {
		clock.set(NOW.minus(Duration.ofDays(91)));
		JsonNode application = created(send("POST", "/api/tracking/applications", """
				{"company": "Acme", "title": "Java Developer", "status": "INTERVIEWING", "contactName": "Anu"}"""));
		reply(application, "{\"repliedBy\": \"Anu\"}");
		clock.set(NOW.minus(Duration.ofDays(1)));
		assertThat(send("DELETE", replyPath(application), null).statusCode()).isEqualTo(200);
		clock.set(NOW);

		assertThat(retention.purge()).isZero();
		assertThat(detail(application).get("contactName").asString()).isEqualTo("Anu");
	}

	@Test
	void gotReplyIsNewestReplyFirstNotNewestApplied() throws Exception {
		JsonNode appliedLateRepliedEarly = add("APPLIED", "2026-11-03");
		JsonNode appliedEarlyRepliedLate = add("INTERVIEWING", "2026-10-01");
		JsonNode none = add("APPLIED", "2026-11-04");
		reply(appliedLateRepliedEarly, "{\"replyReceivedAt\": \"2026-11-03\", \"repliedBy\": \"Anu\"}");
		reply(appliedEarlyRepliedLate, "{\"replyReceivedAt\": \"2026-11-04\", \"repliedBy\": \"Ravi\"}");

		assertThat(ids(tracker("").get("applications"))).as("the default order")
			.containsExactly(id(none), id(appliedLateRepliedEarly), id(appliedEarlyRepliedLate));
		assertThat(ids(tracker("reply=true").get("applications"))).as("newest reply first")
			.containsExactly(id(appliedEarlyRepliedLate), id(appliedLateRepliedEarly));
		assertThat(ids(tracker("reply=true&status=INTERVIEWING").get("applications")))
			.containsExactly(id(appliedEarlyRepliedLate));
		assertThat(tracker("").get("applications").get(0).has("replyReceivedAt")).as("in every list row").isTrue();
	}

	@Test
	void gotReplyAlsoListsRepliedApplicationsWithNoReplyRecordedLast() throws Exception {
		JsonNode repliedByStatus = add("APPLIED", "2026-11-04");
		status(repliedByStatus, "REPLIED");
		JsonNode recorded = add("INTERVIEWING", "2026-10-01");
		reply(recorded, "{\"replyReceivedAt\": \"2026-10-02\", \"repliedBy\": \"Ravi\"}");
		add("APPLIED");

		JsonNode gotReply = tracker("reply=true").get("applications");

		assertThat(ids(gotReply)).containsExactly(id(recorded), id(repliedByStatus));
		assertThat(gotReply.get(1).get("replyReceivedAt").isNull()).isTrue();
		assertThat(gotReply.get(1).get("status").asString()).isEqualTo("REPLIED");
	}

	// The No-response job

	@Test
	void anApplicationAppliedMoreThan21DaysAgoMovesToNoResponseWithASystemRow() throws Exception {
		UUID posting = posting();
		clock.set(NOW.minus(Duration.ofDays(21)).minus(Duration.ofMinutes(1)));
		JsonNode due = created(send("POST", "/api/tracking/postings/" + posting + "/applications", null));
		clock.set(NOW.minus(Duration.ofDays(20)));
		JsonNode recent = add("APPLIED");
		Timestamp activityBefore = lastContactActivity(posting);
		clock.set(NOW);

		NoResponseJob.Outcome outcome = job.run();

		assertThat(outcome).isEqualTo(new NoResponseJob.Outcome(true, 1, 0));
		JsonNode moved = detail(due);
		assertThat(moved.get("status").asString()).isEqualTo("NO_RESPONSE");
		JsonNode latest = moved.get("history").get(0);
		assertThat(latest.get("status").asString()).isEqualTo("NO_RESPONSE");
		assertThat(latest.get("actor").asString()).isEqualTo("SYSTEM");
		assertThat(latest.get("note").asString()).isEqualTo("No progress for 21 days");
		assertThat(latest.get("changedAt").asString()).isEqualTo("2026-11-04T08:30:00+05:30");
		assertThat(detail(recent).get("status").asString()).as("20 days").isEqualTo("APPLIED");
		assertThat(lastContactActivity(posting)).as("not contact activity").isEqualTo(activityBefore);
		assertThat(tracker("status=NO_RESPONSE").get("applications").size()).isOne();

		assertThat(job.run()).as("idempotent").isEqualTo(new NoResponseJob.Outcome(true, 0, 0));
		assertThat(detail(due).get("history").size()).isEqualTo(2);
		assertThat(status(due, "INTERVIEWING").get("status").asString()).as("the user can move it on")
			.isEqualTo("INTERVIEWING");
	}

	@Test
	void referralRequestedAndReferredMoveButRepliedInterviewingAndOfferNeverDo() throws Exception {
		clock.set(NOW.minus(Duration.ofDays(40)));
		JsonNode replied = add("REPLIED");
		JsonNode interviewing = add("INTERVIEWING");
		JsonNode offer = add("OFFER");
		JsonNode rejected = add("REJECTED");
		clock.set(NOW.minus(Duration.ofDays(22)));
		JsonNode referred = add("REFERRED");
		JsonNode requested = add("REFERRAL_REQUESTED");
		clock.set(NOW);

		assertThat(job.run().moved()).isEqualTo(2);

		assertThat(detail(referred).get("status").asString()).isEqualTo("NO_RESPONSE");
		assertThat(detail(requested).get("status").asString()).isEqualTo("NO_RESPONSE");
		assertThat(detail(replied).get("status").asString()).isEqualTo("REPLIED");
		assertThat(detail(interviewing).get("status").asString()).isEqualTo("INTERVIEWING");
		assertThat(detail(offer).get("status").asString()).isEqualTo("OFFER");
		assertThat(detail(rejected).get("history").size()).isOne();
	}

	@Test
	void theLatestHistoryRowCountsNotTheFirst() throws Exception {
		clock.set(NOW.minus(Duration.ofDays(30)));
		JsonNode application = add("APPLIED");
		clock.set(NOW.minus(Duration.ofDays(10)));
		status(application, "REFERRED");
		clock.set(NOW);

		assertThat(job.run().moved()).as("referred 10 days ago").isZero();

		clock.set(NOW.plus(Duration.ofDays(11)));
		assertThat(job.run().moved()).as("referred 21 days ago").isOne();
	}

	@Test
	void aRemovedApplicationIsNeverMoved() throws Exception {
		clock.set(NOW.minus(Duration.ofDays(30)));
		JsonNode application = add("APPLIED");
		clock.set(NOW);
		assertThat(send("DELETE", "/api/tracking/applications/" + id(application), null).statusCode()).isEqualTo(204);

		assertThat(job.run().moved()).isZero();

		assertThat(jdbc.queryForObject("select status from tracking_application where id = ?", String.class,
				UUID.fromString(id(application)))).isEqualTo("APPLIED");
		assertThat(count("select count(*) from tracking_status_history")).isOne();
	}

	@Test
	void theFirstRunAfterADowntimeMovesWhatBecameDueMeanwhile() throws Exception {
		Instant stopped = NOW.minus(Duration.ofDays(3));
		clock.set(stopped.minus(Duration.ofDays(25)));
		JsonNode alreadyDue = add("APPLIED");
		clock.set(stopped.minus(Duration.ofDays(20)));
		JsonNode dueDuringDowntime = add("APPLIED");
		clock.set(stopped.minus(Duration.ofDays(17)));
		JsonNode notYet = add("REFERRED");
		clock.set(stopped);
		assertThat(job.run().moved()).as("the last run before the app stopped").isOne();
		assertThat(detail(dueDuringDowntime).get("status").asString()).as("20 days old when it stopped")
			.isEqualTo("APPLIED");

		// The app was stopped for three days: the first run after the next start catches up.
		clock.set(NOW);
		assertThat(job.run()).isEqualTo(new NoResponseJob.Outcome(true, 1, 0));

		assertThat(detail(alreadyDue).get("status").asString()).isEqualTo("NO_RESPONSE");
		assertThat(detail(dueDuringDowntime).get("status").asString()).isEqualTo("NO_RESPONSE");
		assertThat(detail(dueDuringDowntime).get("history").get(0).get("changedAt").asString())
			.as("moved on the first run after the start").isEqualTo("2026-11-04T08:30:00+05:30");
		assertThat(detail(notYet).get("status").asString()).as("20 days old now").isEqualTo("REFERRED");
	}

	@Test
	void oneApplicationsFailureIsLoggedAndSkippedAndRetriedNextRun() throws Exception {
		clock.set(NOW.minus(Duration.ofDays(30)));
		JsonNode failing = add("APPLIED");
		JsonNode fine = add("APPLIED");
		clock.set(NOW);
		jdbc.execute("create function test_fail_history() returns trigger language plpgsql as $$ begin"
				+ " if new.application_id = '" + id(failing) + "' then raise exception 'test failure'; end if;"
				+ " return new; end; $$");
		jdbc.execute("create trigger test_fail_history before insert on tracking_status_history for each row"
				+ " execute function test_fail_history()");
		try {
			assertThat(job.run()).isEqualTo(new NoResponseJob.Outcome(true, 1, 1));
		}
		finally {
			jdbc.execute("drop trigger if exists test_fail_history on tracking_status_history");
			jdbc.execute("drop function if exists test_fail_history()");
		}
		assertThat(detail(fine).get("status").asString()).isEqualTo("NO_RESPONSE");
		assertThat(detail(failing).get("status").asString()).as("rolled back").isEqualTo("APPLIED");
		assertThat(detail(failing).get("history").size()).isOne();

		assertThat(job.run()).isEqualTo(new NoResponseJob.Outcome(true, 1, 0));
		assertThat(detail(failing).get("status").asString()).isEqualTo("NO_RESPONSE");
	}

	@Test
	void anApplicationMovedOnAfterTheDueListWasReadIsNotMoved() throws Exception {
		clock.set(NOW.minus(Duration.ofDays(30)));
		JsonNode application = add("APPLIED");
		clock.set(NOW);
		Instant cutoff = NOW.minus(Duration.ofDays(21));
		UUID id = UUID.fromString(id(application));
		assertThat(store.dueNoResponse(cutoff)).containsExactly(id);

		status(application, "INTERVIEWING");

		TransactionTemplate tx = new TransactionTemplate(transactionManager);
		Optional<ApplicationRow> locked = tx.execute(status -> store.lockIfDueForNoResponse(id, cutoff));
		assertThat(locked).as("the rule is checked again").isEmpty();
		assertThat(detail(application).get("status").asString()).isEqualTo("INTERVIEWING");
	}

	@Test
	void theJobsLockKeyIsNotThePipelines() {
		assertThat(NoResponseLock.KEY).isNotEqualTo(PipelineLock.KEY);
	}

	@Test
	void nothingHappensWhileAnotherRunHoldsTheJobsLock() throws Exception {
		clock.set(NOW.minus(Duration.ofDays(30)));
		JsonNode application = add("APPLIED");
		clock.set(NOW);

		try (Connection other = dataSource.getConnection()) {
			other.setAutoCommit(true);
			assertThat(advisory(other, "pg_try_advisory_lock")).isTrue();
			try {
				assertThat(job.run()).isEqualTo(new NoResponseJob.Outcome(false, 0, 0));
				assertThat(detail(application).get("status").asString()).isEqualTo("APPLIED");
			}
			finally {
				assertThat(advisory(other, "pg_advisory_unlock")).isTrue();
			}
		}

		assertThat(job.run().moved()).as("once the lock is free").isOne();
	}

	@Test
	void theJobsLockIsNotThePipelines() throws Exception {
		clock.set(NOW.minus(Duration.ofDays(30)));
		JsonNode application = add("APPLIED");
		clock.set(NOW);

		try (Connection other = dataSource.getConnection()) {
			other.setAutoCommit(true);
			try (PreparedStatement statement = other.prepareStatement("select pg_try_advisory_lock(?)")) {
				statement.setLong(1, PipelineLock.KEY);
				statement.execute();
			}
			try {
				assertThat(job.run().moved()).as("the pipeline lock held").isOne();
			}
			finally {
				try (PreparedStatement statement = other.prepareStatement("select pg_advisory_unlock(?)")) {
					statement.setLong(1, PipelineLock.KEY);
					statement.execute();
				}
			}
		}
		assertThat(detail(application).get("status").asString()).isEqualTo("NO_RESPONSE");
	}

	@Test
	void anApplicationRowLockedElsewhereIsSkippedUntilTheNextRun() throws Exception {
		clock.set(NOW.minus(Duration.ofDays(30)));
		JsonNode locked = add("APPLIED");
		JsonNode free = add("APPLIED");
		clock.set(NOW);

		try (Connection other = dataSource.getConnection()) {
			other.setAutoCommit(false);
			try (PreparedStatement statement = other
				.prepareStatement("select 1 from tracking_application where id = ? for update")) {
				statement.setObject(1, UUID.fromString(id(locked)));
				statement.execute();
			}
			try {
				assertThat(job.run()).as("skipped, not failed").isEqualTo(new NoResponseJob.Outcome(true, 1, 0));
			}
			finally {
				other.rollback();
			}
		}
		assertThat(detail(free).get("status").asString()).isEqualTo("NO_RESPONSE");
		assertThat(detail(locked).get("status").asString()).isEqualTo("APPLIED");

		assertThat(job.run().moved()).isOne();
		assertThat(detail(locked).get("status").asString()).isEqualTo("NO_RESPONSE");
	}

	@Test
	void noResponseFreesTheDraftAndAReplyLocksItAgain() throws Exception {
		UUID draft = draft(posting());
		clock.set(NOW.minus(Duration.ofDays(25)));
		JsonNode application = add("APPLIED");
		jdbc.update("update tracking_application set draft_id = ? where id = ?", draft,
				UUID.fromString(id(application)));
		clock.set(NOW);

		assertThat(job.run().moved()).isOne();
		assertThat(sent(draft)).as("No response frees the draft").isFalse();
		assertThat(detail(application).get("undoable").asBoolean()).isFalse();

		assertThat(reply(application, "{\"repliedBy\": \"Anu\"}").get("status").asString()).isEqualTo("REPLIED");
		assertThat(sent(draft)).as("open again, so locked again").isTrue();
	}

	@Test
	void aReplyToADraftSentApplicationKeepsTheDraftSent() throws Exception {
		UUID draft = draft(posting());
		JsonNode application = add("APPLIED");
		jdbc.update("update tracking_application set draft_id = ? where id = ?", draft,
				UUID.fromString(id(application)));

		assertThat(reply(application, "{\"repliedBy\": \"Anu\"}").get("status").asString()).isEqualTo("REPLIED");

		assertThat(sent(draft)).isTrue();
	}

	@Test
	void theSystemNoResponseRowDoesNotExtendContactRetention() throws Exception {
		clock.set(NOW.minus(Duration.ofDays(80)));
		JsonNode application = created(send("POST", "/api/tracking/applications", """
				{"company": "Acme", "title": "Java Developer", "status": "APPLIED", "contactName": "Anu",
				 "contactEmail": "hr@acme.in"}"""));
		clock.set(NOW.minus(Duration.ofDays(5)));
		assertThat(job.run().moved()).isOne();
		assertThat(detail(application).get("history").get(0).get("actor").asString()).isEqualTo("SYSTEM");

		clock.set(NOW.plus(Duration.ofDays(9)));
		assertThat(retention.purge()).as("89 days after the user's last activity").isZero();
		clock.set(NOW.plus(Duration.ofDays(10)).plus(Duration.ofMinutes(1)));
		assertThat(retention.purge()).as("90 days after it, though the SYSTEM row is 15 days old").isOne();

		JsonNode cleared = detail(application);
		assertThat(cleared.get("contactEmail").isNull()).isTrue();
		assertThat(cleared.get("contactsRemoved").asBoolean()).isTrue();
		assertThat(cleared.get("status").asString()).isEqualTo("NO_RESPONSE");
	}

	/** A qualifying posting first seen an hour before {@link #NOW}. */
	private UUID posting() {
		UUID id = UUID.randomUUID();
		jdbc.update("""
				insert into sourcing_posting (id, url, apply_url, company, title, work_mode, location,
				    location_restrictions, date_semantic, description, normalized_company, normalized_title,
				    normalized_location, first_seen_at, stage)
				values (?, ?, ?, 'Simelabs', 'Java Developer', 'HYBRID', 'Kochi', '{}', 'PUBLISHED', 'Java.', 'simelabs',
				    'java developer', 'kochi', ?, 'SCORED')""", id, "https://example.com/" + id,
				"https://apply.example.com/" + id, Timestamp.from(NOW.minus(Duration.ofHours(1))));
		return id;
	}

	/** Adds an unlinked application by hand, in {@code status}, at the clock's time, applied that IST day. */
	private JsonNode add(String status) throws Exception {
		return add(status, null);
	}

	/** As {@link #add(String)}, applied on {@code appliedAt} ({@code null} for the clock's IST day). */
	private JsonNode add(String status, String appliedAt) throws Exception {
		return created(send("POST", "/api/tracking/applications", "{\"company\": \"Acme "
				+ UUID.randomUUID().toString().substring(0, 8).toLowerCase(Locale.ROOT)
				+ "\", \"title\": \"Java Developer\", \"status\": \"" + status + "\""
				+ (appliedAt == null ? "" : ", \"appliedAt\": \"" + appliedAt + "\"") + "}"));
	}

	/** A draft of the posting, marked sent. */
	private UUID draft(UUID posting) {
		UUID draft = UUID.randomUUID();
		jdbc.update("""
				insert into drafting_draft (id, posting_id, engine, profile_version, fact_ids, generated_subject,
				    generated_body, created_at, sent)
				values (?, ?, 'FREE', 'v', '{}', 'Subject', 'Body', ?, true)""", draft, posting, Timestamp.from(NOW));
		return draft;
	}

	private boolean sent(UUID draft) {
		return Boolean.TRUE.equals(jdbc.queryForObject("select sent from drafting_draft where id = ?", Boolean.class,
				draft));
	}

	private JsonNode reply(JsonNode application, String body) throws Exception {
		HttpResponse<String> response = send("PUT", replyPath(application), body);
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		return JSON.readTree(response.body());
	}

	private static String replyPath(JsonNode application) {
		return "/api/tracking/applications/" + id(application) + "/reply";
	}

	private JsonNode status(JsonNode application, String status) throws Exception {
		HttpResponse<String> response = send("PUT", "/api/tracking/applications/" + id(application) + "/status",
				"{\"status\": \"" + status + "\"}");
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		return JSON.readTree(response.body());
	}

	private JsonNode detail(JsonNode application) throws Exception {
		HttpResponse<String> response = send("GET", "/api/tracking/applications/" + id(application), null);
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		return JSON.readTree(response.body());
	}

	private JsonNode tracker(String query) throws Exception {
		HttpResponse<String> response = send("GET", "/api/tracking/applications?" + query, null);
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		return JSON.readTree(response.body());
	}

	private static boolean advisory(Connection connection, String function) throws Exception {
		try (PreparedStatement statement = connection.prepareStatement("select " + function + "(?)")) {
			statement.setLong(1, NoResponseLock.KEY);
			try (ResultSet rows = statement.executeQuery()) {
				return rows.next() && rows.getBoolean(1);
			}
		}
	}

	private static String id(JsonNode application) {
		return application.get("id").asString();
	}

	private static List<String> history(JsonNode application) {
		List<String> rows = new ArrayList<>();
		application.get("history")
			.forEach(row -> rows.add(row.get("status").asString() + " " + row.get("actor").asString() + " "
					+ row.get("changedAt").asString()));
		return rows;
	}

	private static List<String> statuses(JsonNode application) {
		List<String> rows = new ArrayList<>();
		application.get("history")
			.forEach(row -> rows.add(row.get("status").asString() + " " + row.get("actor").asString()));
		return rows;
	}

	private static List<String> ids(JsonNode items) {
		List<String> ids = new ArrayList<>();
		items.forEach(item -> ids.add(item.get("id").asString()));
		return ids;
	}

	private static JsonNode created(HttpResponse<String> response) throws Exception {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
		return JSON.readTree(response.body());
	}

	private Timestamp lastContactActivity(UUID postingId) {
		return jdbc.queryForObject("select last_activity_at from contacts_posting_state where posting_id = ?",
				Timestamp.class, postingId);
	}

	private static void assertProblem(HttpResponse<String> response, int status) throws Exception {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
		assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
				type -> assertThat(type).startsWith("application/problem+json"));
		assertThat(JSON.readTree(response.body()).get("status").asInt()).isEqualTo(status);
	}

	private HttpResponse<String> send(String method, String path, String body) throws IOException, InterruptedException {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
		if (body != null) {
			request.header("Content-Type", "application/json");
		}
		request.method(method,
				body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
		return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
	}

	private int count(String sql, Object... args) {
		Integer count = jdbc.queryForObject(sql, Integer.class, args);
		return count == null ? 0 : count;
	}

}
