package com.jobhunt.sourcing.source.alerts;

/**
 * Reads one site's alert emails: only their HTML or plain text, parsed with Jsoup and never fetched; no link in an
 * email is ever followed (AD-9).
 */
interface AlertParser {

	/**
	 * @param html the email's HTML part, or {@code null}
	 * @param text the email's plain-text part, or {@code null}
	 */
	ParsedAlert parse(String html, String text);

}
