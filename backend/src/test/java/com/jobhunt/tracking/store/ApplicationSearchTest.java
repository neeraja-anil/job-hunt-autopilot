package com.jobhunt.tracking.store;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumSet;
import java.util.Set;

import com.jobhunt.sourcing.WorkMode;
import com.jobhunt.tracking.ApplicationStatus;
import org.junit.jupiter.api.Test;

class ApplicationSearchTest {

	@Test
	void noFilterListsEveryShownApplication() {
		ApplicationSearch.Query query = ApplicationSearch.where(ApplicationFilter.ALL);

		assertThat(query.sql()).isEqualTo(" where removed_at is null");
		assertThat(query.params()).isEmpty();
	}

	@Test
	void blankTextAndCompanyCountAsAbsent() {
		ApplicationSearch.Query query = ApplicationSearch.where(new ApplicationFilter("  ", null, "", null, false, false));

		assertThat(query.sql()).isEqualTo(" where removed_at is null");
		assertThat(query.params()).isEmpty();
	}

	@Test
	void textSearchesCompanyRoleLocationAndContactNameCaseInsensitivelyAsOneBoundValue() {
		ApplicationSearch.Query query = ApplicationSearch.where(new ApplicationFilter(" acme ", Set.of(), null, null,
				false, false));

		assertThat(query.sql()).isEqualTo(" where removed_at is null and (strpos(lower(company), lower(?)) > 0"
				+ " or strpos(lower(title), lower(?)) > 0 or strpos(lower(coalesce(location, '')), lower(?)) > 0"
				+ " or strpos(lower(coalesce(contact_name, '')), lower(?)) > 0)");
		assertThat(query.params()).containsExactly("acme", "acme", "acme", "acme");
	}

	@Test
	void wildcardsAndQuotesStayParameters() {
		ApplicationSearch.Query query = ApplicationSearch.where(new ApplicationFilter("50%_o'clock", Set.of(), null,
				null, false, false));

		assertThat(query.sql()).doesNotContain("50%").doesNotContain("o'clock").doesNotContain("like");
		assertThat(query.params()).containsOnly("50%_o'clock");
	}

	@Test
	void everyFilterIsAndedInAFixedOrder() {
		ApplicationSearch.Query query = ApplicationSearch.where(new ApplicationFilter("java",
				EnumSet.of(ApplicationStatus.OFFER, ApplicationStatus.APPLIED, ApplicationStatus.INTERVIEWING), "ACME",
				WorkMode.REMOTE, true, true));

		assertThat(query.sql()).endsWith(" and status in (?, ?, ?) and lower(company) = lower(?) and work_mode = ?"
				+ " and contact_email is not null and (reply_received_at is not null or status = 'REPLIED')");
		assertThat(query.params()).containsExactly("java", "java", "java", "java", "APPLIED", "INTERVIEWING", "OFFER",
				"ACME", "REMOTE");
	}

	@Test
	void hasContactEmailAloneAddsNoParameter() {
		ApplicationSearch.Query query = ApplicationSearch.where(new ApplicationFilter(null, null, null, null, true, false));

		assertThat(query.sql()).isEqualTo(" where removed_at is null and contact_email is not null");
		assertThat(query.params()).isEmpty();
	}

	@Test
	void theReferralFilterIsTheLinkedPostingsAsOneArrayParameter() {
		java.util.UUID posting = java.util.UUID.fromString("00000000-0000-0000-0000-000000000001");
		ApplicationSearch.Query query = ApplicationSearch.where(ApplicationFilter.ALL.withPostingIds(Set.of(posting)));

		assertThat(query.sql()).isEqualTo(" where removed_at is null and posting_id = any(?::uuid[])");
		assertThat(query.params()).singleElement()
			.isEqualTo(new java.util.UUID[] { posting });
		assertThat(ApplicationSearch.where(ApplicationFilter.ALL.withPostingIds(Set.of())).sql())
			.as("no posting matches none").endsWith(" and posting_id = any(?::uuid[])");
	}

	@Test
	void theListIsNewestAppliedFirst() {
		assertThat(ApplicationSearch.ORDER).isEqualTo(" order by applied_at desc, created_at desc, id");
		assertThat(ApplicationSearch.order(ApplicationFilter.ALL)).isEqualTo(ApplicationSearch.ORDER);
	}

	@Test
	void gotReplyListsOnlyRepliedApplicationsNewestReplyFirst() {
		ApplicationFilter replied = new ApplicationFilter(null, null, null, null, false, true);

		assertThat(ApplicationSearch.where(replied).sql())
			.isEqualTo(" where removed_at is null and (reply_received_at is not null or status = 'REPLIED')");
		assertThat(ApplicationSearch.where(replied).params()).isEmpty();
		assertThat(ApplicationSearch.order(replied))
			.isEqualTo(" order by reply_received_at desc nulls last, applied_at desc, created_at desc, id");
	}

}
