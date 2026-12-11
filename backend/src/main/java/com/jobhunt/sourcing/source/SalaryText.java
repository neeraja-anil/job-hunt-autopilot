package com.jobhunt.sourcing.source;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import java.util.Map;

/** Builds a posting's {@code salary_text} from a source's min, max, currency and period, e.g. "INR 900,000–2,000,000 per year". */
final class SalaryText {

	private static final Map<String, String> PERIODS = Map.ofEntries(Map.entry("annual", "year"),
			Map.entry("annually", "year"), Map.entry("year", "year"), Map.entry("yearly", "year"),
			Map.entry("month", "month"), Map.entry("monthly", "month"), Map.entry("week", "week"),
			Map.entry("weekly", "week"), Map.entry("fortnight", "fortnight"), Map.entry("fortnightly", "fortnight"),
			Map.entry("day", "day"), Map.entry("daily", "day"),
			Map.entry("hour", "hour"), Map.entry("hourly", "hour"));

	private SalaryText() {
	}

	/** The display text, or {@code null} when neither a positive minimum nor a positive maximum is stated. */
	static String format(BigDecimal min, BigDecimal max, String currency, String period) {
		BigDecimal low = positive(min);
		BigDecimal high = positive(max);
		if (low == null && high == null) {
			return null;
		}
		String unit = currency == null || currency.isBlank() ? "" : currency.strip().toUpperCase(Locale.ROOT) + " ";
		String amount;
		if (low != null && high != null) {
			amount = low.compareTo(high) == 0 ? unit + number(low) : unit + number(low) + "–" + number(high);
		}
		else if (low != null) {
			amount = "from " + unit + number(low);
		}
		else {
			amount = "up to " + unit + number(high);
		}
		return amount + per(period);
	}

	private static BigDecimal positive(BigDecimal value) {
		return value != null && value.signum() > 0 ? value : null;
	}

	private static String number(BigDecimal value) {
		return new DecimalFormat("#,##0.##", DecimalFormatSymbols.getInstance(Locale.ROOT)).format(value);
	}

	/** {@code " per year"} and so on; nothing for a missing or unknown period. */
	private static String per(String period) {
		String unit = period == null ? null : PERIODS.get(period.strip().toLowerCase(Locale.ROOT));
		return unit == null ? "" : " per " + unit;
	}

}
