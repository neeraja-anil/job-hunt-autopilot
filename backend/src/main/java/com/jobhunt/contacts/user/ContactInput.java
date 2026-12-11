package com.jobhunt.contacts.user;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.jobhunt.contacts.extract.EmailAddresses;
import com.jobhunt.contacts.extract.PhoneNumbers;
import com.jobhunt.contacts.store.ContactFields;

/** Checks and normalizes what the user typed into a contact's fields. */
final class ContactInput {

	static final int MAX_TEXT = 200;

	static final int MAX_EMAIL = 320;

	static final int MAX_URL = 2000;

	private ContactInput() {
	}

	/**
	 * The fields to store.
	 * @throws InvalidContactException naming every problem, when no field is given or any is invalid
	 */
	static ContactFields fields(ContactRequest request) {
		List<String> problems = new ArrayList<>();
		String name = text(request.name(), "Name", MAX_TEXT, problems);
		String role = text(request.role(), "Role", MAX_TEXT, problems);
		String profileUrl = text(request.profileUrl(), "Profile link", MAX_URL, problems);
		String email = text(request.email(), "Email", MAX_EMAIL, problems);
		String phone = text(request.phone(), "Phone", MAX_TEXT, problems);
		if (profileUrl != null && !https(profileUrl)) {
			problems.add("Profile link must be an https:// link.");
		}
		if (email != null) {
			if (EmailAddresses.valid(email)) {
				email = EmailAddresses.normalize(email);
			}
			else {
				problems.add("Email is not a valid address.");
			}
		}
		if (phone != null) {
			String typed = phone;
			phone = PhoneNumbers.userPhone(typed).orElse(null);
			if (phone == null) {
				problems.add("Phone must be an Indian mobile, an Indian landline with its STD code, or an international"
						+ " number starting with +.");
			}
		}
		if (problems.isEmpty() && name == null && role == null && profileUrl == null && email == null && phone == null) {
			problems.add("Give at least one of name, role, profile link, email or phone.");
		}
		if (!problems.isEmpty()) {
			throw new InvalidContactException(String.join(" ", problems));
		}
		return new ContactFields(name, role, profileUrl, email, phone);
	}

	/** The trimmed text, {@code null} when absent or blank. */
	private static String text(String value, String field, int max, List<String> problems) {
		if (value == null || value.isBlank()) {
			return null;
		}
		String stripped = value.strip();
		if (stripped.length() > max) {
			problems.add(field + " is longer than " + max + " characters.");
		}
		return stripped;
	}

	/** An absolute {@code https://} URL with a host, and nothing a browser would read differently. */
	private static boolean https(String url) {
		if (!url.toLowerCase(Locale.ROOT).startsWith("https://")) {
			return false;
		}
		try {
			URI uri = new URI(url);
			return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && !uri.getHost().isBlank();
		}
		catch (URISyntaxException ex) {
			return false;
		}
	}

	/** What the user typed cannot be stored; the message says why, for the user. */
	static final class InvalidContactException extends RuntimeException {

		InvalidContactException(String message) {
			super(message);
		}

	}

}
