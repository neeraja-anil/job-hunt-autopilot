package com.jobhunt.platform;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

class IstTest {

	@Test
	void theIstDateChangesAt1830Utc() {
		assertThat(Ist.today(Clock.fixed(Instant.parse("2026-11-03T18:29:59Z"), ZoneOffset.UTC)))
			.isEqualTo(LocalDate.of(2026, 11, 3));
		assertThat(Ist.today(Clock.fixed(Instant.parse("2026-11-03T18:30:00Z"), ZoneOffset.UTC)))
			.isEqualTo(LocalDate.of(2026, 11, 4));
	}

	@Test
	void isAsiaKolkata() {
		assertThat(Ist.ZONE.getId()).isEqualTo("Asia/Kolkata");
	}

}
