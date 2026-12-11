package com.jobhunt.sourcing.source;

import java.util.Objects;

/**
 * One company board on the watch list, as an ATS adapter receives it in its {@link FetchContext} (AD-2, AD-19).
 * @param company the company its postings are credited to, as the watch list names it
 * @param ats the board's ATS
 * @param token the board's token at that ATS ({@code acme} in {@code boards.greenhouse.io/acme})
 */
public record WatchedBoard(String company, AtsType ats, String token) {

	public WatchedBoard {
		if (company == null || company.isBlank()) {
			throw new IllegalArgumentException("company must not be blank");
		}
		Objects.requireNonNull(ats, "ats");
		if (token == null || token.isBlank()) {
			throw new IllegalArgumentException("token must not be blank");
		}
	}

	/** The key of this board's baseline (AD-4): {@code {ats}:{token}}, such as {@code greenhouse:acme}. */
	public String baselineKey() {
		return ats.sourceName() + ":" + token;
	}

	@Override
	public String toString() {
		return ats.label() + " board '" + token + "' (" + company + ")";
	}

}
