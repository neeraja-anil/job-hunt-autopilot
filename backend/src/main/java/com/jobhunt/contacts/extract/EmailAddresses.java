package com.jobhunt.contacts.extract;

import java.util.Locale;
import java.util.regex.Pattern;

/** Email addresses as {@code contacts} stores them: {@code local@domain.tld}, lower-cased. */
public final class EmailAddresses {

	/** A local part, an {@code @}, then dot-separated domain labels ending in a TLD of 2 or more letters. */
	static final String ADDRESS = "[A-Za-z0-9_%+-][A-Za-z0-9._%+-]*@(?:[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?\\.)+"
			+ "[A-Za-z]{2,}";

	/**
	 * An address in free text. Neither side may run on into more address characters, so a sentence's full stop after
	 * the TLD is left out, and so is any leading punctuation before the local part.
	 */
	static final Pattern IN_TEXT = Pattern.compile("(?<![A-Za-z0-9._%+-])" + ADDRESS + "(?![A-Za-z0-9-])");

	private static final Pattern WHOLE = Pattern.compile(ADDRESS);

	private EmailAddresses() {
	}

	/** Whether {@code address}, trimmed, is one whole valid address. */
	public static boolean valid(String address) {
		return address != null && WHOLE.matcher(address.strip()).matches();
	}

	/** The stored form: trimmed and lower-cased. */
	public static String normalize(String address) {
		return address.strip().toLowerCase(Locale.ROOT);
	}

}
