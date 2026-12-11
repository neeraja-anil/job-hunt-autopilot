package com.jobhunt.sourcing.source.alerts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import com.jobhunt.platform.mail.FakeMailboxPort;
import com.jobhunt.platform.mail.MailboxException;
import com.jobhunt.platform.mail.MailboxMessage;
import com.jobhunt.sourcing.DateSemantic;
import com.jobhunt.sourcing.WorkMode;
import com.jobhunt.sourcing.source.ConsumedMessage;
import com.jobhunt.sourcing.source.FetchBatch;
import com.jobhunt.sourcing.source.FetchContext;
import com.jobhunt.sourcing.source.NormalizedPosting;
import com.jobhunt.sourcing.source.SourceFetchException;
import org.junit.jupiter.api.Test;

import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class AlertJobSourceTest {

	private static final Instant RUN = Instant.parse("2026-11-22T00:00:00Z");

	private static final Instant RECEIVED = Instant.parse("2026-11-21T15:08:34Z");

	private final FakeMailboxPort mailbox = new FakeMailboxPort();

	private final AlertJobSource source = new AlertJobSource(mailbox);

	@Test
	void eachJobIsAPreliminaryPostingCreditedToItsSite() {
		mailbox.add(AlertMessages.linkedIn("<li-1@linkedin.com>", RECEIVED,
				List.<String[]>of(new String[] { "4012345678", "Java Backend Developer", "Acme Labs", "Kochi, Kerala (Hybrid)" },
						new String[] { "4012345679", "Spring Boot Developer", "Nimbus", "Bengaluru (On-site)" },
						new String[] { "4012345680", "Java Developer", "Harbor", "India (Remote)" })));

		FetchBatch batch = source.fetch(context(Set.of()));

		assertThat(source.name()).isEqualTo("alerts");
		assertThat(source.feedsWatchList()).isTrue();
		assertThat(batch.skipped()).isZero();
		assertThat(batch.postings()).extracting(NormalizedPosting::sourceName, NormalizedPosting::externalId,
				NormalizedPosting::url, NormalizedPosting::applyUrl, NormalizedPosting::title,
				NormalizedPosting::company, NormalizedPosting::location, NormalizedPosting::workMode)
			.containsExactly(
					tuple("linkedin", "4012345678", "https://www.linkedin.com/jobs/view/4012345678",
							"https://www.linkedin.com/jobs/view/4012345678", "Java Backend Developer", "Acme Labs",
							"Kochi, Kerala (Hybrid)", WorkMode.HYBRID),
					tuple("linkedin", "4012345679", "https://www.linkedin.com/jobs/view/4012345679",
							"https://www.linkedin.com/jobs/view/4012345679", "Spring Boot Developer", "Nimbus",
							"Bengaluru (On-site)", WorkMode.UNKNOWN),
					tuple("linkedin", "4012345680", "https://www.linkedin.com/jobs/view/4012345680",
							"https://www.linkedin.com/jobs/view/4012345680", "Java Developer", "Harbor",
							"India (Remote)", WorkMode.REMOTE));
		assertThat(batch.postings()).allSatisfy(posting -> {
			assertThat(posting.description()).as("preliminary").isNull();
			assertThat(posting.postedAt()).isEqualTo(RECEIVED);
			assertThat(posting.dateSemantic()).isEqualTo(DateSemantic.PUBLISHED);
			assertThat(posting.salaryText()).isNull();
			assertThat(posting.locationRestrictions()).isEmpty();
			assertThat(posting.publishedContacts()).isEmpty();
		});
		assertThat(batch.consumedMessages())
			.containsExactly(new ConsumedMessage("<li-1@linkedin.com>", "linkedin", RECEIVED, 3));
	}

	@Test
	void eachSiteIsCreditedFromItsSenderDomainAndSubdomains() {
		mailbox.add(AlertMessages.fixture("<n-1@naukri.com>", "naukrialerts@naukri.com", RECEIVED,
				"naukri-recommended.html"));
		mailbox.add(AlertMessages.fixture("<i-1@indeed.com>", "alert@jobalert.indeed.com", RECEIVED.plusSeconds(1),
				"indeed-synthetic.html"));

		FetchBatch batch = source.fetch(context(Set.of()));

		assertThat(batch.postings()).extracting(NormalizedPosting::sourceName).containsOnly("naukri", "indeed");
		assertThat(batch.postings()).filteredOn(posting -> posting.sourceName().equals("naukri")).hasSize(15);
		assertThat(batch.consumedMessages()).extracting(ConsumedMessage::messageId, ConsumedMessage::site,
				ConsumedMessage::postingsFound)
			.containsExactly(tuple("<n-1@naukri.com>", "naukri", 15), tuple("<i-1@indeed.com>", "indeed", 3));
	}

	@Test
	void mailFromAnotherSenderIsIgnoredAndNotConsumed() {
		mailbox.add(AlertMessages.fixture("<x-1@example.com>", "jobs@example.com", RECEIVED,
				"linkedin-backend-bengaluru.html"));
		mailbox.add(AlertMessages.fixture("<x-2@linkedin.com.evil.example>", "a@linkedin.com.evil.example", RECEIVED,
				"linkedin-backend-bengaluru.html"));

		FetchBatch batch = source.fetch(context(Set.of()));

		assertThat(batch.postings()).isEmpty();
		assertThat(batch.consumedMessages()).isEmpty();
		assertThat(batch.skipped()).isZero();
	}

	@Test
	void anAlertWithNoRecognizableJobIsConsumedWithNoPostingsAndCountedAsSkipped() {
		mailbox.add(AlertMessages.withoutJobs("<li-2@linkedin.com>", AlertMessages.LINKEDIN_SENDER, RECEIVED));
		mailbox.add(AlertMessages.fixture("<n-2@naukri.com>", "donotreply@naukri.com", RECEIVED.plusSeconds(1),
				"naukri-neo-early-alert.html"));

		FetchBatch batch = source.fetch(context(Set.of()));

		assertThat(batch.postings()).isEmpty();
		assertThat(batch.skipped()).isEqualTo(2);
		assertThat(batch.consumedMessages()).extracting(ConsumedMessage::messageId, ConsumedMessage::postingsFound)
			.containsExactly(tuple("<li-2@linkedin.com>", 0), tuple("<n-2@naukri.com>", 0));
	}

	@Test
	void theSameJobInTwoAlertsIsOnePosting() {
		mailbox.add(AlertMessages.fixture("<li-a@linkedin.com>", AlertMessages.LINKEDIN_SENDER, RECEIVED,
				"linkedin-backend-bengaluru.html"));
		mailbox.add(AlertMessages.fixture("<li-b@linkedin.com>", AlertMessages.LINKEDIN_SENDER,
				RECEIVED.plusSeconds(3600), "linkedin-software-engineer.html"));

		FetchBatch batch = source.fetch(context(Set.of()));

		// Socure, Ericsson and Amazon's jobs are in both digests.
		assertThat(batch.postings()).hasSize(6 + 6 - 3);
		assertThat(batch.postings()).extracting(NormalizedPosting::externalId).doesNotHaveDuplicates();
		assertThat(batch.postings()).filteredOn(posting -> posting.externalId().equals("4493202067"))
			.singleElement()
			.extracting(NormalizedPosting::postedAt)
			.as("the first email's received time")
			.isEqualTo(RECEIVED);
		assertThat(batch.consumedMessages()).extracting(ConsumedMessage::postingsFound).containsExactly(6, 6);
	}

	@Test
	void consumedMessagesAreNotReadAgain() {
		mailbox.add(AlertMessages.fixture("<li-a@linkedin.com>", AlertMessages.LINKEDIN_SENDER, RECEIVED,
				"linkedin-backend-bengaluru.html"));

		FetchBatch batch = source.fetch(context(Set.of("<li-a@linkedin.com>")));

		assertThat(mailbox.calls()).containsExactly(Set.of("<li-a@linkedin.com>"));
		assertThat(batch.postings()).isEmpty();
		assertThat(batch.consumedMessages()).isEmpty();
	}

	@Test
	void aMailboxFailureFailsTheSourceWithItsMessage() {
		mailbox.failWith(new MailboxException("Gmail is not set up: set IMAP_USERNAME and IMAP_APP_PASSWORD"));

		assertThatThrownBy(() -> source.fetch(context(Set.of()))).isInstanceOf(SourceFetchException.class)
			.hasMessage("Gmail is not set up: set IMAP_USERNAME and IMAP_APP_PASSWORD");
	}

	@Test
	void anAlertWithNoBodyIsConsumedWithNoJob() {
		MailboxMessage broken = new MailboxMessage("<li-x@linkedin.com>", AlertMessages.LINKEDIN_SENDER, "x", RECEIVED,
				null, null);
		mailbox.add(broken);

		FetchBatch batch = source.fetch(context(Set.of()));

		assertThat(batch.consumedMessages()).extracting(ConsumedMessage::postingsFound).containsExactly(0);
		assertThat(batch.skipped()).isEqualTo(1);
	}

	@Test
	void withTheMailboxOffThereIsNoAlertsSourceAndNoMailbox() {
		new ApplicationContextRunner()
			.withBean(java.time.Clock.class, java.time.Clock::systemUTC)
			.withUserConfiguration(AlertJobSource.class, com.jobhunt.platform.mail.ImapMailbox.class)
			.withPropertyValues("jobhunt.mailbox.enabled=false")
			.run(context -> {
				assertThat(context).hasNotFailed();
				assertThat(context).doesNotHaveBean(AlertJobSource.class);
				assertThat(context).doesNotHaveBean(com.jobhunt.platform.mail.MailboxPort.class);
			});
		new ApplicationContextRunner()
			.withBean(java.time.Clock.class, java.time.Clock::systemUTC)
			.withUserConfiguration(AlertJobSource.class, com.jobhunt.platform.mail.ImapMailbox.class)
			.withPropertyValues("jobhunt.mailbox.enabled=true")
			.run(context -> {
				assertThat(context).hasNotFailed();
				assertThat(context).hasSingleBean(AlertJobSource.class);
				assertThat(context).hasSingleBean(com.jobhunt.platform.mail.MailboxPort.class);
			});
	}

	private static FetchContext context(Set<String> consumed) {
		return new FetchContext(RUN, List.of("Java Developer"), List.of(), consumed);
	}

}
