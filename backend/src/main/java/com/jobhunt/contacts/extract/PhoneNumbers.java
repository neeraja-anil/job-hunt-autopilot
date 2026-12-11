package com.jobhunt.contacts.extract;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Phone numbers as {@code contacts} stores them, the same way {@code sourcing} stores published ones: only the digits,
 * and a {@code +} when the number starts with one. Two numbers that differ only in their Indian prefix ({@code +91},
 * {@code 91} or {@code 0}) or in spacing are the same number: they share a {@link #key}.
 */
public final class PhoneNumbers {

	/** E.164 allows at most 15 digits. */
	static final int MAX_DIGITS = 15;

	private PhoneNumbers() {
	}

	/**
	 * The stored form of a number the user typed or a source published.
	 * @return empty when it has no digits or more than {@value #MAX_DIGITS}
	 */
	public static Optional<String> normalize(String number) {
		String stripped = number.strip();
		String digits = stripped.replaceAll("[^0-9]", "");
		if (digits.isEmpty() || digits.length() > MAX_DIGITS) {
			return Optional.empty();
		}
		return Optional.of(stripped.startsWith("+") ? "+" + digits : digits);
	}

	/** Only digits, spaces, hyphens, dots and brackets, with an optional leading {@code +}. */
	private static final Pattern TYPED = Pattern.compile("\\+?[0-9 ().\\-]+");

	/** Digits allowed in an international ({@code +}, non-Indian) number the user types. */
	static final int MIN_INTERNATIONAL_DIGITS = 8;

	/**
	 * The stored form of a number the user typed, when it is one: an Indian mobile or landline with its STD code, as
	 * the extractor accepts them (a landline needs a prefix or a separator), or an international number written with
	 * a leading {@code +} and {@value #MIN_INTERNATIONAL_DIGITS} to {@value #MAX_DIGITS} digits.
	 * @return empty for anything else, such as "after 5pm" or a bare 5-digit number
	 */
	public static Optional<String> userPhone(String typed) {
		String stripped = typed.strip();
		if (!TYPED.matcher(stripped).matches()) {
			return Optional.empty();
		}
		boolean plus = stripped.startsWith("+");
		String digits = stripped.replaceAll("[^0-9]", "");
		boolean grouped = !stripped.substring(plus ? 1 : 0).matches("[0-9]+");
		if (ContactExtractor.phone(digits, plus, grouped).isPresent()) {
			return Optional.of((plus ? "+" : "") + digits);
		}
		boolean international = plus && !digits.startsWith("91") && digits.length() >= MIN_INTERNATIONAL_DIGITS
				&& digits.length() <= MAX_DIGITS;
		return international ? Optional.of("+" + digits) : Optional.empty();
	}

	/**
	 * What two numbers are compared on: an Indian number's 10-digit national number (without its {@code +91},
	 * {@code 91} or {@code 0} prefix); any other number's digits.
	 */
	public static String key(String number) {
		boolean plus = number.strip().startsWith("+");
		String digits = number.replaceAll("[^0-9]", "");
		return national(digits, plus).orElse(digits);
	}

	/**
	 * The 10-digit Indian national number, when {@code digits} is one with an optional prefix: {@code +91} (when
	 * {@code plus}), {@code 91} or {@code 0}. Its first digit is never 0.
	 */
	static Optional<String> national(String digits, boolean plus) {
		String national;
		if (plus) {
			national = digits.length() == 12 && digits.startsWith("91") ? digits.substring(2) : null;
		}
		else if (digits.length() == 12 && digits.startsWith("91")) {
			national = digits.substring(2);
		}
		else if (digits.length() == 11 && digits.startsWith("0")) {
			national = digits.substring(1);
		}
		else {
			national = digits.length() == 10 ? digits : null;
		}
		return national != null && national.charAt(0) != '0' ? Optional.of(national) : Optional.empty();
	}

	/** Whether a national number is a mobile: it starts with 6, 7, 8 or 9. Any other is a landline with STD code. */
	static boolean mobile(String national) {
		return national.charAt(0) >= '6';
	}

}
