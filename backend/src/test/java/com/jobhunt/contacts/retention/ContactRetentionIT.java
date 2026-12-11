package com.jobhunt.contacts.retention;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import com.jobhunt.TestcontainersConfiguration;
import com.jobhunt.contacts.ContactsTestConfig;
import com.jobhunt.contacts.store.ContactStore;
import com.jobhunt.platform.SettableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Contact retention (story 8): details go 90 days after the last contact activity (published contacts of a posting
 * with no activity, 90 days after they were first seen), with the description redacted; bookkeeping and postings
 * stay.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({ TestcontainersConfiguration.class, ContactsTestConfig.class })
class ContactRetentionIT {

	private static final Instant NOW = ContactsTestConfig.NOW;

	@Autowired
	private ContactRetention retention;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private SettableClock clock;

	@Autowired
	private ContactStore store;

	@BeforeEach
	void startEmpty() {
		jdbc.execute("truncate pipeline_run cascade");
		jdbc.execute("truncate tracking_status_history, tracking_application, drafting_draft, drafting_referral_draft,"
				+ " contacts_referral_candidate, contacts_contact, contacts_posting_state,"
				+ " contacts_suppressed_value, scoring_score,"
				+ " sourcing_posting_contact, sourcing_posting_source, sourcing_posting");
		clock.set(NOW);
	}

	@Test
	void contactsLastActive91DaysAgoAreDeletedWithThePublishedOnesAndTheDescriptionIsRedacted() {
		UUID old = posting("Mail HR@Simelabs.com or call +91 98470 12345. Java 17.");
		published(old, "hr@simelabs.com", Duration.ofDays(120));
		contact(old, "PUBLISHED", "hr@simelabs.com");
		contact(old, "USER", "anu@simelabs.com");
		suppressed(old, "EMAIL:careers@simelabs.com");
		state(old, NOW.minus(Duration.ofDays(91)), NOW.minus(Duration.ofDays(91)));
		UUID recent = posting("Mail careers@acme.in.");
		published(recent, "hr@acme.in", Duration.ofDays(120));
		contact(recent, "EXTRACTED", "careers@acme.in");
		state(recent, null, NOW.minus(Duration.ofDays(89)));

		int deleted = retention.purge();

		assertThat(deleted).as("two contacts and one published contact").isEqualTo(3);
		assertThat(count("select count(*) from contacts_contact where posting_id = ?", old)).isZero();
		assertThat(count("select count(*) from sourcing_posting_contact where posting_id = ?", old)).isZero();
		assertThat(count("select count(*) from contacts_suppressed_value where posting_id = ?", old)).isZero();
		assertThat(description(old)).isEqualTo("Mail [contact removed] or call [contact removed]. Java 17.");
		assertThat(jdbc.queryForMap("select not_found_at, purged_at from contacts_posting_state where posting_id = ?",
				old))
			.as("not found is kept; the purge is recorded")
			.containsEntry("not_found_at", Timestamp.from(NOW.minus(Duration.ofDays(91))))
			.containsEntry("purged_at", Timestamp.from(NOW));
		assertThat(count("select count(*) from sourcing_posting where id = ?", old)).as("the posting is kept").isOne();

		assertThat(count("select count(*) from contacts_contact where posting_id = ?", recent)).isOne();
		assertThat(count("select count(*) from sourcing_posting_contact where posting_id = ?", recent))
			.as("kept with the posting's recent activity").isOne();
		assertThat(description(recent)).isEqualTo("Mail careers@acme.in.");
	}

	@Test
	void publishedContactsOfAPostingWithNoActivityGo90DaysAfterTheyWereFirstSeen() {
		UUID dropped = posting("Mail hr@quiet.in. Java.");
		published(dropped, "hr@quiet.in", Duration.ofDays(91));
		published(dropped, "jobs@quiet.in", Duration.ofDays(10));
		UUID fresh = posting("Mail hr@fresh.in.", Duration.ofDays(89));
		published(fresh, "hr@fresh.in", Duration.ofDays(89));
		UUID inactive = posting("Mail hr@old.in.");
		published(inactive, "hr@old.in", Duration.ofDays(200));
		state(inactive, null, NOW.minus(Duration.ofDays(91)));
		jdbc.update("update contacts_posting_state set purged_at = ? where posting_id = ?",
				Timestamp.from(NOW.minus(Duration.ofDays(60))), inactive);

		assertThat(retention.purge()).isEqualTo(2);

		assertThat(jdbc.queryForList("select value from sourcing_posting_contact where posting_id = ?", String.class,
				dropped))
			.containsExactly("jobs@quiet.in");
		assertThat(description(dropped)).isEqualTo("Mail [contact removed]. Java.");
		assertThat(count("select count(*) from sourcing_posting_contact where posting_id = ?", fresh)).isOne();
		assertThat(description(fresh)).isEqualTo("Mail hr@fresh.in.");
		assertThat(count("select count(*) from sourcing_posting_contact where posting_id = ?", inactive))
			.as("published after its purge, and its last activity is old").isZero();
	}

	@Test
	void anOldDescriptionWithContactsOnlyInItsTextIsRedactedOnce() {
		UUID old = posting("Mail careers@oldco.in or call 98470 12345. Java.", Duration.ofDays(91));
		UUID young = posting("Mail careers@youngco.in. Java.", Duration.ofDays(89));
		UUID active = posting("Mail careers@activeco.in. Java.", Duration.ofDays(200));
		state(active, null, NOW.minus(Duration.ofDays(10)));

		retention.purge();

		assertThat(description(old)).isEqualTo("Mail [contact removed] or call [contact removed]. Java.");
		assertThat(redactedAt(old)).isEqualTo(Timestamp.from(NOW));
		assertThat(description(young)).isEqualTo("Mail careers@youngco.in. Java.");
		assertThat(redactedAt(young)).isNull();
		assertThat(description(active)).as("recent contact activity").isEqualTo("Mail careers@activeco.in. Java.");
		assertThat(redactedAt(active)).isNull();

		clock.set(NOW.plus(Duration.ofDays(1)));
		retention.purge();

		assertThat(redactedAt(old)).as("a second purge touches nothing").isEqualTo(Timestamp.from(NOW));
		assertThat(description(old)).isEqualTo("Mail [contact removed] or call [contact removed]. Java.");
		assertThat(redactedAt(young)).isNull();
	}

	@Test
	void aPurgedPostingIsNotPurgedAgainUntilNewActivity() {
		UUID old = posting("Java.");
		contact(old, "USER", "anu@simelabs.com");
		state(old, null, NOW.minus(Duration.ofDays(91)));
		assertThat(retention.purge()).isOne();
		assertThat(store.duePurge(ContactRetention.cutoff(NOW))).isEmpty();

		assertThat(retention.purge()).as("nothing to process").isZero();

		jdbc.update("update contacts_posting_state set last_activity_at = ? where posting_id = ?",
				Timestamp.from(NOW.plusSeconds(1)), old);
		clock.set(NOW.plus(Duration.ofDays(91)));
		assertThat(store.duePurge(ContactRetention.cutoff(clock.instant()))).containsExactly(old);
	}

	@Test
	void aContactAddedAfterTheSelectionSurvives() {
		UUID old = posting("Java.");
		contact(old, "USER", "anu@simelabs.com");
		state(old, null, NOW.minus(Duration.ofDays(91)));
		Instant cutoff = ContactRetention.cutoff(NOW);
		assertThat(store.duePurge(cutoff)).containsExactly(old);

		// The user adds a contact between the selection and the posting's purge.
		contact(old, "USER", "priya@simelabs.com");
		jdbc.update("update contacts_posting_state set last_activity_at = ? where posting_id = ?", Timestamp.from(NOW),
				old);

		assertThat(retention.purgePosting(old, cutoff, NOW)).isZero();
		assertThat(count("select count(*) from contacts_contact where posting_id = ?", old)).isEqualTo(2);
	}

	@Test
	void exactlyNinetyDaysIsStillKept() {
		UUID boundary = posting("Java.");
		contact(boundary, "USER", "anu@simelabs.com");
		state(boundary, null, NOW.minus(Duration.ofDays(90)));

		assertThat(retention.purge()).isZero();
		clock.set(NOW.plusSeconds(1));
		assertThat(retention.purge()).isOne();
	}

	private UUID posting(String description) {
		return posting(description, Duration.ofDays(120));
	}

	private UUID posting(String description, Duration firstSeenAgo) {
		UUID id = UUID.randomUUID();
		jdbc.update("""
				insert into sourcing_posting (id, url, apply_url, company, title, work_mode, location,
				    location_restrictions, date_semantic, description, normalized_company, normalized_title,
				    normalized_location, first_seen_at, stage)
				values (?, ?, ?, 'Simelabs', 'Java Developer', 'HYBRID', 'Kochi', '{}', 'PUBLISHED', ?, 'simelabs',
				    'java developer', 'kochi', ?, 'CONTACTS_READY')""", id, "https://example.com/" + id,
				"https://example.com/" + id, description, Timestamp.from(NOW.minus(firstSeenAgo)));
		return id;
	}

	private void published(UUID postingId, String email, Duration ago) {
		jdbc.update("""
				insert into sourcing_posting_contact (id, posting_id, source_name, kind, value, first_seen_at)
				values (gen_random_uuid(), ?, 'infopark', 'EMAIL', ?, ?)""", postingId, email,
				Timestamp.from(NOW.minus(ago)));
	}

	private void suppressed(UUID postingId, String key) {
		jdbc.update("insert into contacts_suppressed_value (posting_id, value_key, created_at) values (?, ?, now())",
				postingId, key);
	}

	private Timestamp redactedAt(UUID postingId) {
		return jdbc.queryForObject("select description_redacted_at from sourcing_posting where id = ?", Timestamp.class,
				postingId);
	}

	private String description(UUID postingId) {
		return jdbc.queryForObject("select description from sourcing_posting where id = ?", String.class, postingId);
	}

	private void contact(UUID postingId, String origin, String email) {
		jdbc.update("""
				insert into contacts_contact (id, posting_id, origin, source_name, email, created_at, updated_at)
				values (gen_random_uuid(), ?, ?, ?, ?, now(), now())""", postingId, origin,
				origin.equals("PUBLISHED") ? "infopark" : null, email);
	}

	private void state(UUID postingId, Instant notFoundAt, Instant lastActivityAt) {
		jdbc.update("insert into contacts_posting_state (posting_id, not_found_at, last_activity_at) values (?, ?, ?)",
				postingId, notFoundAt == null ? null : Timestamp.from(notFoundAt), Timestamp.from(lastActivityAt));
	}

	private int count(String sql, Object... args) {
		Integer count = jdbc.queryForObject(sql, Integer.class, args);
		return count == null ? 0 : count;
	}

}
