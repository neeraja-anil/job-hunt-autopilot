package com.jobhunt.contacts.store;

/**
 * The fields of a contact as stored: each {@code null} when absent, at least one set.
 * @param email lower-cased
 * @param phone digits with an optional leading {@code +}
 */
public record ContactFields(String name, String role, String profileUrl, String email, String phone) {

	public ContactFields {
		if (name == null && role == null && profileUrl == null && email == null && phone == null) {
			throw new IllegalArgumentException("a contact needs at least one field");
		}
	}

	public static ContactFields email(String email) {
		return new ContactFields(null, null, null, email, null);
	}

	public static ContactFields phone(String phone) {
		return new ContactFields(null, null, null, null, phone);
	}

}
