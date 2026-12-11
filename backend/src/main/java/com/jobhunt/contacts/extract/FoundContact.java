package com.jobhunt.contacts.extract;

import java.util.Objects;

import com.jobhunt.sourcing.ContactKind;

/**
 * An email or phone found in a posting's description.
 * @param value the stored form: a lower-cased email, or a phone of digits with an optional leading {@code +}
 */
public record FoundContact(ContactKind kind, String value) {

	public FoundContact {
		Objects.requireNonNull(kind, "kind");
		Objects.requireNonNull(value, "value");
	}

	/** What a duplicate is judged on: the email, or the phone's {@link PhoneNumbers#key}. */
	public String key() {
		return key(kind, value);
	}

	/** The duplicate key of any stored email or phone. */
	public static String key(ContactKind kind, String value) {
		return kind + ":" + (kind == ContactKind.EMAIL ? EmailAddresses.normalize(value) : PhoneNumbers.key(value));
	}

}
