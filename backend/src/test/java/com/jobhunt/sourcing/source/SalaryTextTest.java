package com.jobhunt.sourcing.source;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

class SalaryTextTest {

	@Test
	void rangeWithCurrencyAndPeriod() {
		assertThat(SalaryText.format(new BigDecimal("900000"), new BigDecimal("2000000"), "INR", "annual"))
			.isEqualTo("INR 900,000–2,000,000 per year");
		assertThat(SalaryText.format(new BigDecimal("12.5"), new BigDecimal("20"), "usd", "hourly"))
			.isEqualTo("USD 12.5–20 per hour");
	}

	@Test
	void oneSidedOrEqualBounds() {
		assertThat(SalaryText.format(new BigDecimal("50000"), null, "EUR", "yearly")).isEqualTo("from EUR 50,000 per year");
		assertThat(SalaryText.format(null, new BigDecimal("3000"), "USD", "monthly")).isEqualTo("up to USD 3,000 per month");
		assertThat(SalaryText.format(new BigDecimal("10"), new BigDecimal("10"), null, null)).isEqualTo("10");
	}

	@Test
	void fortnightlyIsMappedAndAnUnknownPeriodIsLeftOut() {
		assertThat(SalaryText.format(new BigDecimal("4000"), null, "AUD", "fortnightly"))
			.isEqualTo("from AUD 4,000 per fortnight");
		assertThat(SalaryText.format(new BigDecimal("10"), null, "USD", "per-task")).isEqualTo("from USD 10");
		assertThat(SalaryText.format(new BigDecimal("10"), null, "USD", " ")).isEqualTo("from USD 10");
	}

	@Test
	void noAmountMeansNoSalaryText() {
		assertThat(SalaryText.format(null, null, "INR", "annual")).isNull();
		assertThat(SalaryText.format(BigDecimal.ZERO, null, "INR", "annual")).isNull();
	}

}
