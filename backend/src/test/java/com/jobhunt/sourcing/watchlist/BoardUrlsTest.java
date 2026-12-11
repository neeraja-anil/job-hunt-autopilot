package com.jobhunt.sourcing.watchlist;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;

import com.jobhunt.sourcing.source.AtsType;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class BoardUrlsTest {

	@ParameterizedTest
	@CsvSource({ "https://boards.greenhouse.io/acme/jobs/123, GREENHOUSE, acme",
			"https://boards.greenhouse.io/acme, GREENHOUSE, acme",
			"https://job-boards.greenhouse.io/Acme/jobs/4567?gh_src=x, GREENHOUSE, acme",
			"https://boards.greenhouse.io/embed/job_app?for=acme&token=123, GREENHOUSE, acme",
			"http://jobs.lever.co/acme-labs/ad208490-4052-4f91-a57e-433f2d1e484b/apply, LEVER, acme-labs",
			"https://JOBS.LEVER.CO/acme, LEVER, acme",
			"https://jobs.ashbyhq.com/Ashby/7458d4e9-da2e-47bd-98cb-adfda43d42b2/application, ASHBY, ashby",
			"https://apply.workable.com/huggingface/j/81B46579FE/, WORKABLE, huggingface",
			"https://apply.workable.com/acme.io, WORKABLE, acme.io" })
	void recognizesABoardLink(String link, AtsType ats, String token) {
		assertThat(BoardUrls.parse(link)).contains(new BoardUrls.Board(ats, token));
	}

	@ParameterizedTest
	@ValueSource(strings = { "https://www.linkedin.com/jobs/view/4012345678", "https://careers.acme.com/jobs/1",
			"https://jobs.eu.lever.co/acme", "https://boards.eu.greenhouse.io/acme",
			"https://job-boards.eu.greenhouse.io/acme", "https://api.lever.co/v0/postings/acme",
			"https://boards-api.greenhouse.io/v1/boards/acme/jobs", "https://apply.workable.com/j/81B46579FE",
			"https://jobs.lever.co/", "https://jobs.lever.co/acme%20labs", "ftp://jobs.lever.co/acme",
			"https://boards.greenhouse.io/embed/job_app?token=123", "not a url at all", "",
			"https://evil.com/jobs.lever.co/acme", "https://jobs.lever.co.evil.com/acme" })
	void anyOtherLinkIsNotABoard(String link) {
		assertThat(BoardUrls.parse(link)).isEmpty();
	}

	@ParameterizedTest
	@CsvSource({ "Acme, acme", "' acme-labs ', acme-labs", "a.b_c, a.b_c" })
	void acceptsATokenInLowerCase(String raw, String token) {
		assertThat(BoardUrls.token(raw)).contains(token);
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "-acme", "acme labs", "acme/x", "ácme" })
	void refusesABadToken(String raw) {
		assertThat(BoardUrls.token(raw)).isEqualTo(Optional.empty());
	}

}
