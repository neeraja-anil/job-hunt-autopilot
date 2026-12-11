package com.jobhunt.sourcing.watchlist;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class NameGuessTokensTest {

	@Test
	void triesTheNameWithoutSpacesThenWithHyphens() {
		assertThat(NameGuessProbe.tokens("acme labs")).containsExactly("acmelabs", "acme-labs");
	}

	@Test
	void aOneWordNameIsOneToken() {
		assertThat(NameGuessProbe.tokens("acme")).containsExactly("acme");
	}

	@Test
	void aNameThatMakesNoValidTokenIsNotProbed() {
		assertThat(NameGuessProbe.tokens("ācme")).isEmpty();
	}

}
