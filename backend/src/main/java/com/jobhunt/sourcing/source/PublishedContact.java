package com.jobhunt.sourcing.source;

import java.util.Locale;
import java.util.Objects;

import com.jobhunt.sourcing.ContactKind;

/**
 * A hiring contact the source publishes in a structured place of the posting (AD-2), such as Infopark's company
 * card. Contacts in the free description text are not this: the {@code contacts} step finds those (AD-20).
 * @param kind email or phone
 * @param value the normalized value: a lower-cased email, or a phone of digits with an optional leading {@code +}
 */
public record PublishedContact(ContactKind kind, String value) {

	public PublishedContact {
		Objects.requireNonNull(kind, "kind");
		if (value == null || value.isBlank()) {
			throw new IllegalArgumentException("value must not be blank");
		}
	}

	/** An email contact, trimmed and lower-cased. */
	public static PublishedContact email(String address) {
		return new PublishedContact(ContactKind.EMAIL, address.strip().toLowerCase(Locale.ROOT));
	}

	/** A phone contact keeping only the digits, and a {@code +} when the number starts with one. */
	public static PublishedContact phone(String number) {
		String stripped = number.strip();
		String digits = stripped.replaceAll("[^0-9]", "");
		if (digits.isEmpty()) {
			throw new IllegalArgumentException("a phone needs digits: " + number);
		}
		return new PublishedContact(ContactKind.PHONE, stripped.startsWith("+") ? "+" + digits : digits);
	}

}
