package com.jobhunt.sourcing.posting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobhunt.sourcing.PastedPosting;
import com.jobhunt.sourcing.PastedPostingRejectedException;
import com.jobhunt.sourcing.WorkMode;
import com.jobhunt.sourcing.source.NormalizedPosting;
import org.junit.jupiter.api.Test;

/** How {@link PostingIntakeService} turns the pasted fields into a {@code paste} posting: identity and checks. */
class PostingIntakeNormalizeTest {

	private static final String DESCRIPTION = "Java Backend Developer.\nSpring Boot and Kafka.";

	@Test
	void aUrlPasteIsKeyedByTheHashOfItsNormalizedUrl() {
		NormalizedPosting posting = PostingIntakeService.normalize(new PastedPosting(
				" https://www.linkedin.com/jobs/view/123?trk=x ", " Java  Backend Developer ", "Acme", "Kochi", null,
				" 8–12 LPA ", DESCRIPTION));

		assertThat(posting.sourceName()).isEqualTo("paste");
		assertThat(posting.externalId())
			.isEqualTo(PostingIntakeService.sha256("https://www.linkedin.com/jobs/view/123"));
		assertThat(posting.url()).isEqualTo("https://www.linkedin.com/jobs/view/123?trk=x");
		assertThat(posting.applyUrl()).isEqualTo(posting.url());
		assertThat(posting.title()).isEqualTo("Java Backend Developer");
		assertThat(posting.workMode()).as("defaults to unknown").isEqualTo(WorkMode.UNKNOWN);
		assertThat(posting.salaryText()).isEqualTo("8–12 LPA");
		assertThat(posting.description()).isEqualTo(DESCRIPTION);
		assertThat(posting.postedAt()).as("paste is exempt from the 24h rule").isNull();
	}

	@Test
	void aTextOnlyPasteIsKeyedByTheHashOfItsNormalizedTextAndHasNoLinks() {
		NormalizedPosting posting = PostingIntakeService
			.normalize(new PastedPosting("  ", "Java Developer", "Acme", null, WorkMode.REMOTE, null, DESCRIPTION));

		assertThat(posting.externalId()).as("company and title join the text")
			.isEqualTo(PostingIntakeService.sha256("acme\njava developer\njava backend developer. spring boot and kafka."));
		assertThat(posting.url()).isNull();
		assertThat(posting.applyUrl()).isNull();
		assertThat(posting.location()).as("not stated").isEmpty();
		assertThat(posting.workMode()).isEqualTo(WorkMode.REMOTE);
	}

	@Test
	void titleCompanyAndDescriptionAreRequired() {
		assertThatThrownBy(() -> PostingIntakeService
			.normalize(new PastedPosting(null, " ", "Acme", null, null, null, DESCRIPTION)))
			.isInstanceOf(PastedPostingRejectedException.class)
			.hasMessageContaining("title");
		assertThatThrownBy(() -> PostingIntakeService
			.normalize(new PastedPosting(null, "Java Developer", null, null, null, null, DESCRIPTION)))
			.isInstanceOf(PastedPostingRejectedException.class)
			.hasMessageContaining("company");
		assertThatThrownBy(() -> PostingIntakeService
			.normalize(new PastedPosting(null, "Java Developer", "Acme", null, null, null, "<p> </p>")))
			.isInstanceOf(PastedPostingRejectedException.class)
			.hasMessageContaining("description");
	}

	@Test
	void aDescriptionMayBeUpTo50000Characters() {
		String longest = "Java ".repeat(10_000);
		assertThat(PostingIntakeService
			.normalize(new PastedPosting(null, "Java Developer", "Acme", null, null, null, longest))
			.description()).hasSize(longest.length() - 1);
		assertThatThrownBy(() -> PostingIntakeService
			.normalize(new PastedPosting(null, "Java Developer", "Acme", null, null, null, longest + "x")))
			.isInstanceOf(PastedPostingRejectedException.class)
			.hasMessageContaining("50000");
	}

	@Test
	void twoRolesSharingADescriptionHaveTwoIdentities() {
		String java = PostingIntakeService
			.normalize(new PastedPosting(null, "Java Developer", "Acme", null, null, null, DESCRIPTION))
			.externalId();
		String react = PostingIntakeService
			.normalize(new PastedPosting(null, "React Developer", "Acme", null, null, null, DESCRIPTION))
			.externalId();
		String otherCompany = PostingIntakeService
			.normalize(new PastedPosting(null, "Java Developer", "Initech", null, null, null, DESCRIPTION))
			.externalId();
		String respaced = PostingIntakeService
			.normalize(new PastedPosting(null, " JAVA  developer ", "Acme Pvt Ltd", null, null, null,
					DESCRIPTION.toUpperCase().replace("\n", "\n\n")))
			.externalId();
		assertThat(java).isNotEqualTo(react).isNotEqualTo(otherCompany).isEqualTo(respaced);
	}

	@Test
	void theDescriptionLimitIsJudgedAfterHtmlIsStripped() {
		String text = "Java ".repeat(9_999) + "Java";
		String html = "<div><p>" + text + "</p></div>" + "<span></span>".repeat(100);
		assertThat(html.length()).isGreaterThan(50_000);
		assertThat(PostingIntakeService
			.normalize(new PastedPosting(null, "Java Developer", "Acme", null, null, null, html))
			.description()).hasSize(text.length());
	}

	@Test
	void titleCompanyAndLocationMayBeUpTo300CharactersAndSalaryUpTo200() {
		String f300 = "a".repeat(300);
		String s200 = "b".repeat(200);
		NormalizedPosting longest = PostingIntakeService
			.normalize(new PastedPosting(null, f300, f300, f300, null, s200, DESCRIPTION));
		assertThat(longest.title()).hasSize(300);
		assertThat(longest.company()).hasSize(300);
		assertThat(longest.location()).hasSize(300);
		assertThat(longest.salaryText()).hasSize(200);
		String f301 = f300 + "a";
		assertThatThrownBy(() -> PostingIntakeService
			.normalize(new PastedPosting(null, f301, "Acme", null, null, null, DESCRIPTION)))
			.isInstanceOf(PastedPostingRejectedException.class).hasMessageContaining("title");
		assertThatThrownBy(() -> PostingIntakeService
			.normalize(new PastedPosting(null, "Java", f301, null, null, null, DESCRIPTION)))
			.isInstanceOf(PastedPostingRejectedException.class).hasMessageContaining("company");
		assertThatThrownBy(() -> PostingIntakeService
			.normalize(new PastedPosting(null, "Java", "Acme", f301, null, null, DESCRIPTION)))
			.isInstanceOf(PastedPostingRejectedException.class).hasMessageContaining("location");
		assertThatThrownBy(() -> PostingIntakeService
			.normalize(new PastedPosting(null, "Java", "Acme", null, null, s200 + "b", DESCRIPTION)))
			.isInstanceOf(PastedPostingRejectedException.class).hasMessageContaining("salary");
	}

	@Test
	void collectedPostingsStillNeedTheirUrlsAndLocation() {
		assertThatThrownBy(() -> new NormalizedPosting("himalayas", "1", null, null, "Acme", "Java Developer",
				WorkMode.REMOTE, "Remote", java.util.List.of(), null, com.jobhunt.sourcing.DateSemantic.PUBLISHED,
				null, null, java.util.List.of()))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new NormalizedPosting("himalayas", "1", "https://x.io/1", "https://x.io/1", "Acme",
				"Java Developer", WorkMode.REMOTE, " ", java.util.List.of(), null,
				com.jobhunt.sourcing.DateSemantic.PUBLISHED, null, null, java.util.List.of()))
			.isInstanceOf(IllegalArgumentException.class);
	}

}
