package com.jobhunt.tracking.user;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import com.jobhunt.sourcing.WorkMode;
import com.jobhunt.tracking.ApplicationChannel;
import com.jobhunt.tracking.store.ApplicationFields;

/** Checks and normalizes what the user typed into an application's fields. */
final class ApplicationInput {

	static final int MAX_COMPANY = 200;

	static final int MAX_TITLE = 300;

	static final int MAX_TEXT = 200;

	static final int MAX_EMAIL = 320;

	static final int MAX_PHONE = 50;

	static final int MAX_URL = 2000;

	/** Who replied ("Mark replied"), at most this many characters. */
	static final int MAX_REPLIED_BY = 200;

	private static final Pattern EMAIL = Pattern.compile("[^\\s@]+@[^\\s@.]+(\\.[^\\s@.]+)+");

	private static final Pattern PHONE_CHARACTERS = Pattern.compile("[0-9+()./\\s-]+");

	private ApplicationInput() {
	}

	/**
	 * The fields to store.
	 * @param appliedAtIfAbsent the date when none is given
	 * @param channelIfAbsent the channel when none is given
	 * @param workModeIfAbsent the work mode when none is given
	 * @param today today in IST; a later date is refused
	 * @throws InvalidApplicationException naming every problem
	 */
	static ApplicationFields fields(ApplicationFieldsRequest request, LocalDate appliedAtIfAbsent,
			ApplicationChannel channelIfAbsent, WorkMode workModeIfAbsent, LocalDate today) {
		List<String> problems = new ArrayList<>();
		String company = text(request.company(), "Company", MAX_COMPANY, problems);
		String title = text(request.title(), "Role", MAX_TITLE, problems);
		if (company == null) {
			problems.add("Company is required.");
		}
		if (title == null) {
			problems.add("Role is required.");
		}
		String jobUrl = text(request.jobUrl(), "Job link", MAX_URL, problems);
		if (jobUrl != null && !webLink(jobUrl)) {
			problems.add("Job link must be an http:// or https:// link.");
		}
		String location = text(request.location(), "Location", MAX_TEXT, problems);
		LocalDate appliedAt = request.appliedAt() == null ? appliedAtIfAbsent : request.appliedAt();
		if (appliedAt.isAfter(today)) {
			problems.add("Applied date cannot be in the future.");
		}
		String contactName = text(request.contactName(), "Contact name", MAX_TEXT, problems);
		String contactRole = text(request.contactRole(), "Contact role", MAX_TEXT, problems);
		String contactEmail = text(request.contactEmail(), "Contact email", MAX_EMAIL, problems);
		if (contactEmail != null) {
			if (validEmail(contactEmail)) {
				contactEmail = contactEmail.toLowerCase(Locale.ROOT);
			}
			else {
				problems.add("Contact email is not a valid address.");
			}
		}
		String contactPhone = text(request.contactPhone(), "Contact phone", MAX_PHONE, problems);
		if (contactPhone != null) {
			contactPhone = contactPhone.replaceAll("\\s+", " ");
			if (!validPhone(contactPhone)) {
				problems.add("Contact phone must be 6 to 15 digits, with only +, spaces, hyphens, dots or brackets"
						+ " besides.");
			}
		}
		boolean notFound = Boolean.TRUE.equals(request.contactNotFound());
		if (notFound && (contactName != null || contactRole != null || contactEmail != null || contactPhone != null)) {
			problems.add("A contact cannot be both given and “not found”.");
		}
		if (!problems.isEmpty()) {
			throw new InvalidApplicationException(String.join(" ", problems));
		}
		WorkMode workMode = request.workMode() == null ? workModeIfAbsent : request.workMode();
		ApplicationChannel channel = request.channel() == null ? channelIfAbsent : request.channel();
		return new ApplicationFields(company, title, jobUrl, workMode, location, appliedAt, channel, contactName,
				contactRole, contactEmail, contactPhone, notFound);
	}

	static boolean validEmail(String email) {
		return email.length() <= MAX_EMAIL && EMAIL.matcher(email).matches();
	}

	/** 6 to 15 digits, with only {@code +}, spaces, hyphens, dots, slashes or brackets besides. */
	static boolean validPhone(String phone) {
		long digits = phone.chars().filter(Character::isDigit).count();
		return phone.length() <= MAX_PHONE && PHONE_CHARACTERS.matcher(phone).matches() && digits >= 6 && digits <= 15;
	}

	/** {@code value} cut to {@code max} characters; {@code null} stays {@code null}. */
	static String cut(String value, int max) {
		if (value == null) {
			return null;
		}
		String stripped = value.strip();
		return stripped.length() <= max ? stripped : stripped.substring(0, max).strip();
	}

	/** A posting's link as the tracker stores it, or {@code null} when it is not http(s) or too long to keep whole. */
	static String prefillLink(String url) {
		return url != null && url.strip().length() <= MAX_URL && webLink(url.strip()) ? url.strip() : null;
	}

	/** A contact's email lower-cased, or {@code null} when the tracker would refuse it. */
	static String prefillEmail(String email) {
		return email != null && validEmail(email.strip()) ? email.strip().toLowerCase(Locale.ROOT) : null;
	}

	/** A contact's phone, or {@code null} when the tracker would refuse it. */
	static String prefillPhone(String phone) {
		if (phone == null) {
			return null;
		}
		String collapsed = phone.strip().replaceAll("\\s+", " ");
		return validPhone(collapsed) ? collapsed : null;
	}

	/**
	 * The reply to record: its date (today when absent) and who replied, trimmed; the name's limit counts characters
	 * (code points), as the database does, so an emoji counts once.
	 * @param appliedAt the date the user applied; an earlier date is refused
	 * @param today today in IST; a later date is refused
	 * @throws InvalidApplicationException naming every problem
	 */
	static Reply reply(ReplyRequest request, LocalDate appliedAt, LocalDate today) {
		List<String> problems = new ArrayList<>();
		String repliedBy = request == null || request.repliedBy() == null || request.repliedBy().isBlank() ? null
				: request.repliedBy().strip();
		if (repliedBy == null) {
			problems.add("Who replied is required.");
		}
		else if (repliedBy.codePointCount(0, repliedBy.length()) > MAX_REPLIED_BY) {
			problems.add("Who replied is longer than " + MAX_REPLIED_BY + " characters.");
		}
		LocalDate receivedAt = request == null || request.replyReceivedAt() == null ? today
				: request.replyReceivedAt();
		if (receivedAt.isAfter(today)) {
			problems.add("Reply date cannot be in the future.");
		}
		else if (receivedAt.isBefore(appliedAt)) {
			problems.add("Reply date cannot be before the date applied.");
		}
		if (!problems.isEmpty()) {
			throw new InvalidApplicationException(String.join(" ", problems));
		}
		return new Reply(receivedAt, repliedBy);
	}

	/** A checked reply: the IST date and who replied, trimmed. */
	record Reply(LocalDate receivedAt, String repliedBy) {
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

	/** An absolute {@code http://} or {@code https://} URL with a host. */
	static boolean webLink(String url) {
		String lower = url.toLowerCase(Locale.ROOT);
		if (!lower.startsWith("https://") && !lower.startsWith("http://")) {
			return false;
		}
		try {
			URI uri = new URI(url);
			return uri.getHost() != null && !uri.getHost().isBlank();
		}
		catch (URISyntaxException ex) {
			return false;
		}
	}

	/** What the user typed cannot be stored; the message says why, for the user. */
	static final class InvalidApplicationException extends RuntimeException {

		InvalidApplicationException(String message) {
			super(message);
		}

	}

}
