package com.jobhunt.contacts;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import com.jobhunt.drafting.DraftEngine;
import com.jobhunt.drafting.DraftingAttempt;
import com.jobhunt.drafting.DraftingReport;
import com.jobhunt.drafting.Drafts;
import com.jobhunt.platform.SettableClock;
import com.jobhunt.sourcing.CollectionReport;
import com.jobhunt.sourcing.CollectionReport.SourceResult;
import com.jobhunt.sourcing.PostingCollector;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * The contacts integration tests' one shared context: a platform clock fixed at {@link #NOW} that a test may move,
 * a collector that collects nothing, so each test inserts its own postings, and the real contacts step, which a test
 * can make throw ({@link SwitchableContacts}). Claude is not configured (the test
 * key is blank), so scoring uses the free keyword engine and nothing reaches the network. The drafting step that
 * follows contacts drafts nothing here ({@link NoDrafts}), so a posting stays where the contacts step leaves it;
 * {@code DraftingIT} covers drafting.
 */
@TestConfiguration(proxyBeanMethods = false)
public class ContactsTestConfig {

	/** 2026-11-04 08:30 IST. */
	public static final Instant NOW = Instant.parse("2026-11-04T03:00:00Z");

	@Bean
	@Primary
	SettableClock settableClock() {
		return new SettableClock(NOW);
	}

	@Bean
	@Primary
	PostingCollector emptyCollector() {
		return runStart -> new CollectionReport(runStart,
				List.of(new SourceResult("infopark", 0, 0, 0, 0, 0, 0, false, null)));
	}

	@Bean
	@Primary
	SwitchableContacts switchableContacts(@Qualifier("postingContactsService") PostingContacts real) {
		return new SwitchableContacts(real);
	}

	@Bean
	@Primary
	NoDrafts noDrafts() {
		return new NoDrafts();
	}

	/** A drafting step that drafts nothing and moves nothing. */
	public static final class NoDrafts implements Drafts {

		@Override
		public DraftingReport draftAllReady(int llmCallsUsed, Consumer<DraftingAttempt> onAttempt) {
			return new DraftingReport(0, 0, 0, 0, 300, 0, 0, 0, DraftEngine.FREE);
		}

		@Override
		public DraftingReport draftReady(Collection<UUID> postingIds, int llmCallsUsed,
				Consumer<DraftingAttempt> onAttempt) {
			return draftAllReady(llmCallsUsed, onAttempt);
		}

	}

	/** The real contacts step, unless set to throw. */
	public static final class SwitchableContacts implements PostingContacts {

		private final PostingContacts real;

		private volatile RuntimeException failure;

		SwitchableContacts(PostingContacts real) {
			this.real = real;
		}

		/** Makes the whole step throw; {@code null} for the real one. */
		public void failWith(RuntimeException failure) {
			this.failure = failure;
		}

		@Override
		public ContactsReport recordAllScored(Consumer<ContactsAttempt> onAttempt) {
			throwIfSet();
			return real.recordAllScored(onAttempt);
		}

		@Override
		public ContactsReport recordScored(Collection<UUID> postingIds, Consumer<ContactsAttempt> onAttempt) {
			throwIfSet();
			return real.recordScored(postingIds, onAttempt);
		}

		private void throwIfSet() {
			RuntimeException toThrow = failure;
			if (toThrow != null) {
				throw toThrow;
			}
		}

	}

}
