package com.jobhunt.contacts.user;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.jobhunt.contacts.store.ReferralCandidateStore.CandidateFields;

/** Checks and normalizes what the user typed into a referral candidate's fields. */
final class ReferralInput {

	static final int MAX_TEXT = 200;

	static final int MAX_NOTES = 2000;

	static final int MAX_URL = 2000;

	private ReferralInput() {
	}

	/**
	 * The fields to store.
	 * @throws ContactInput.InvalidContactException naming every problem, when the name is missing or a field is
	 * invalid
	 */
	static CandidateFields fields(ReferralCandidateRequest request) {
		List<String> problems = new ArrayList<>();
		ReferralCandidateRequest given = request == null ? new ReferralCandidateRequest(null, null, null, null) : request;
		String name = text(given.name(), "Name", MAX_TEXT, problems);
		String role = text(given.role(), "Role", MAX_TEXT, problems);
		String profileUrl = text(given.profileUrl(), "Profile link", MAX_URL, problems);
		String notes = given.notes() == null || given.notes().isBlank() ? null
				: given.notes().replace("\r\n", "\n").strip();
		if (notes != null && notes.length() > MAX_NOTES) {
			problems.add("Notes are longer than " + MAX_NOTES + " characters.");
		}
		if (name == null) {
			problems.add("Name is required.");
		}
		if (profileUrl != null && !linkedInProfile(profileUrl)) {
			problems.add("Profile link must be an https:// linkedin.com link.");
		}
		if (!problems.isEmpty()) {
			throw new ContactInput.InvalidContactException(String.join(" ", problems));
		}
		return new CandidateFields(name, role, profileUrl, notes);
	}

	/** The trimmed one-line text, {@code null} when absent or blank. */
	private static String text(String value, String field, int max, List<String> problems) {
		if (value == null || value.isBlank()) {
			return null;
		}
		String stripped = value.strip().replaceAll("\\s+", " ");
		if (stripped.length() > max) {
			problems.add(field + " is longer than " + max + " characters.");
		}
		return stripped;
	}

	/**
	 * An absolute {@code https://} URL on {@code linkedin.com} or one of its subdomains, with no user info and nothing
	 * a browser would read differently. It is only stored and shown as a link; the app never requests it (AD-9).
	 */
	static boolean linkedInProfile(String url) {
		if (!url.toLowerCase(Locale.ROOT).startsWith("https://")) {
			return false;
		}
		try {
			URI uri = new URI(url);
			String host = uri.getHost();
			if (!"https".equalsIgnoreCase(uri.getScheme()) || host == null || uri.getRawUserInfo() != null) {
				return false;
			}
			String lower = host.toLowerCase(Locale.ROOT);
			return lower.equals("linkedin.com") || lower.endsWith(".linkedin.com");
		}
		catch (URISyntaxException ex) {
			return false;
		}
	}

}
