package com.jobhunt.contacts.extract;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.jobhunt.sourcing.ContactKind;

/**
 * Finds the emails and Indian phone numbers in a posting's description (AD-20). Pure and deterministic: no Claude
 * call, no network.
 * <ul>
 * <li><b>Emails:</b> {@code local@domain.tld}, lower-cased, with any trailing punctuation left out. Emails are found
 * first, in the whole text, so a link that follows one ({@code hr@acme.in/careers}) never hides it.</li>
 * <li><b>Phones:</b> Indian numbers only: a mobile ({@code [6-9]} then 9 digits) or a landline with its STD code (10
 * digits starting 1–5). Either may carry a {@code +91}, {@code 91} or {@code 0} prefix, with spaces, hyphens, dots
 * or brackets inside. A landline written as 10 bare digits, with no prefix and no separator, is not taken: without
 * either it reads as any other 10-digit figure.</li>
 * <li>Not phones: digits inside URLs or emails, digits that run on into letters, numbers labelled as an identifier
 * (within {@value #LABEL_WINDOW} characters after {@code ID}, {@code Ref}, {@code Req}, {@code No.} or {@code #},
 * except a phone's own {@code Phone No.} or {@code Mob No.}), and runs whose digit count fits no Indian number, such
 * as dates ({@code 2026-11-03}), years, salaries ({@code 1200000}) and PIN codes ({@code 682030}).</li>
 * </ul>
 * Each value is returned once, emails first, then phones, each in the order it first appears.
 */
public final class ContactExtractor {

	/** What {@link #redact} puts in place of each email and phone. */
	public static final String REDACTED = "[contact removed]";

	/** Links, whose digits are never phones: {@code https://…}, {@code www.…} and {@code host.tld/…}. */
	private static final Pattern URL = Pattern
		.compile("(?i)(?:https?://|www\\.)\\S+|\\b[a-z0-9][a-z0-9.-]*\\.[a-z]{2,}/\\S*");

	private static final Pattern DIGITS = Pattern.compile("\\d+");

	/** What may sit between two digit groups of one number: up to 3 spaces, hyphens, dots or brackets. */
	private static final Pattern SEPARATOR = Pattern.compile("[ \\t\\u00A0().\\-]{1,3}");

	/** The most digits an Indian number has: {@code 91} and the 10-digit national number. */
	private static final int MAX_PHONE_DIGITS = 12;

	/** How far before a number an identifier label is looked for. */
	static final int LABEL_WINDOW = 12;

	/** An identifier label ending just before a number, with only punctuation or spaces between. */
	private static final Pattern ID_LABEL = Pattern.compile("(?i)(?:\\b(id|ref|req|no)\\b\\.?|#)[\\s:#.\\-]*$");

	/** A phone word before {@code No.}, as in {@code Mobile No. 98470 12345}: that number is a phone. */
	private static final Pattern PHONE_WORD = Pattern
		.compile("(?i)\\b(?:ph|phone|mob|mobile|contact|tel|telephone|cell|whatsapp)\\.?\\s*$");

	private ContactExtractor() {
	}

	/** The contacts in {@code description}; empty for {@code null} or blank text. */
	public static List<FoundContact> extract(String description) {
		Map<String, FoundContact> found = new LinkedHashMap<>();
		for (Span span : spans(description)) {
			found.putIfAbsent(span.contact().key(), span.contact());
		}
		return List.copyOf(found.values());
	}

	/**
	 * {@code text} with every email and phone that {@link #extract} would find replaced by {@value #REDACTED}; the rest
	 * is unchanged. {@code null} stays {@code null}.
	 */
	public static String redact(String text) {
		if (text == null) {
			return null;
		}
		List<Span> spans = new ArrayList<>(spans(text));
		spans.sort(Comparator.comparingInt(Span::start).reversed());
		StringBuilder redacted = new StringBuilder(text);
		for (Span span : spans) {
			redacted.replace(span.start(), span.end(), REDACTED);
		}
		return redacted.toString();
	}

	/** Every email, then every phone, with where it is in {@code description}; spans never overlap. */
	private static List<Span> spans(String description) {
		if (description == null || description.isBlank()) {
			return List.of();
		}
		List<Span> spans = new ArrayList<>();
		StringBuilder text = new StringBuilder(description);
		Matcher emails = EmailAddresses.IN_TEXT.matcher(description);
		while (emails.find()) {
			spans.add(new Span(emails.start(), emails.end(),
					new FoundContact(ContactKind.EMAIL, EmailAddresses.normalize(emails.group()))));
		}
		spans.forEach(span -> blank(text, span.start(), span.end()));
		mask(text, URL);
		spans.addAll(phones(text.toString()));
		return spans;
	}

	/** Every Indian phone number in {@code text}, in order, as digits with a leading {@code +} when written with one. */
	static List<Span> phones(String text) {
		List<Span> phones = new ArrayList<>();
		List<Group> chain = new ArrayList<>();
		Matcher digits = DIGITS.matcher(text);
		Group previous = null;
		while (digits.find()) {
			Group group = new Group(digits.start(), digits.end(), digits.group(), runsIntoLetters(text, digits));
			boolean joined = previous != null && !previous.boxed() && !group.boxed()
					&& SEPARATOR.matcher(text.substring(previous.end(), group.start())).matches();
			if (!joined) {
				phones.addAll(phonesIn(chain, text));
				chain.clear();
			}
			if (!group.boxed()) {
				chain.add(group);
			}
			previous = group;
		}
		phones.addAll(phonesIn(chain, text));
		return phones;
	}

	/**
	 * The numbers in one chain of joined digit groups, left to right. From each group, the longest run of groups that
	 * reads as an Indian number is taken; when none does, the next group is tried.
	 */
	private static List<Span> phonesIn(List<Group> chain, String text) {
		List<Span> phones = new ArrayList<>();
		int plusAt = chain.isEmpty() ? -1 : plusBefore(text, chain.getFirst().start());
		if (plusAt >= 0 && !chain.getFirst().digits().startsWith("91")) {
			// Another country's number, such as +1 415 555 0100: none of its groups is an Indian number.
			return phones;
		}
		int i = 0;
		while (i < chain.size()) {
			boolean plus = i == 0 && plusAt >= 0;
			int last = -1;
			String number = null;
			StringBuilder digits = new StringBuilder();
			for (int j = i; j < chain.size(); j++) {
				digits.append(chain.get(j).digits());
				if (digits.length() > MAX_PHONE_DIGITS) {
					break;
				}
				if (phone(digits.toString(), plus, j > i).isPresent()) {
					last = j;
					number = (plus ? "+" : "") + digits;
				}
			}
			if (last < 0) {
				i++;
				continue;
			}
			int start = plus ? plusAt : chain.get(i).start();
			if (!afterIdLabel(text, start)) {
				phones.add(new Span(start, chain.get(last).end(), new FoundContact(ContactKind.PHONE, number)));
			}
			i = last + 1;
		}
		return phones;
	}

	/**
	 * The national number when {@code digits} is an Indian phone: a mobile, or a landline with its STD code, which
	 * needs a prefix or a separator.
	 * @param grouped whether the digits were written in more than one group
	 */
	static Optional<String> phone(String digits, boolean plus, boolean grouped) {
		return PhoneNumbers.national(digits, plus)
			.filter(national -> PhoneNumbers.mobile(national) || grouped || digits.length() > national.length());
	}

	/** Whether an identifier label ({@code ID}, {@code Ref}, {@code Req}, {@code No.}, {@code #}) just precedes. */
	private static boolean afterIdLabel(String text, int start) {
		// One character more than the window, so a label's word boundary is judged against what precedes it.
		int from = Math.max(0, start - LABEL_WINDOW - 1);
		Matcher label = ID_LABEL.matcher(text.substring(from, start));
		if (!label.find() || (label.start() == 0 && from > 0 && label.group(1) != null)) {
			return false;
		}
		if (!"no".equalsIgnoreCase(label.group(1))) {
			return true;
		}
		int labelAt = from + label.start();
		return !PHONE_WORD.matcher(text.substring(Math.max(0, labelAt - 16), labelAt)).find();
	}

	/**
	 * Where a {@code +} sits just before the group, possibly with a space or an opening bracket between; -1 when
	 * there is none.
	 */
	private static int plusBefore(String text, int start) {
		for (int k = start - 1; k >= 0 && k >= start - 3; k--) {
			char c = text.charAt(k);
			if (c == '+') {
				return k;
			}
			if (c != ' ' && c != '(') {
				return -1;
			}
		}
		return -1;
	}

	/** Digits touching a letter or underscore are part of a word or code, such as {@code REQ2026} or {@code 5yrs}. */
	private static boolean runsIntoLetters(String text, Matcher digits) {
		return (digits.start() > 0 && wordChar(text.charAt(digits.start() - 1)))
				|| (digits.end() < text.length() && wordChar(text.charAt(digits.end())));
	}

	private static boolean wordChar(char c) {
		return Character.isLetter(c) || c == '_';
	}

	private static void mask(StringBuilder text, Pattern pattern) {
		Matcher matcher = pattern.matcher(text);
		List<int[]> spans = new ArrayList<>();
		while (matcher.find()) {
			spans.add(new int[] { matcher.start(), matcher.end() });
		}
		spans.forEach(span -> blank(text, span[0], span[1]));
	}

	/** Replaces a span with spaces, keeping every other position where it was. */
	private static void blank(StringBuilder text, int start, int end) {
		for (int k = start; k < end; k++) {
			text.setCharAt(k, ' ');
		}
	}

	/** One run of digits; {@code boxed} when it touches a letter, so it belongs to no number. */
	private record Group(int start, int end, String digits, boolean boxed) {
	}

	/** A found contact and the characters it was written in, {@code [start, end)}. */
	record Span(int start, int end, FoundContact contact) {
	}

}
