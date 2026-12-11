package com.jobhunt.sourcing;

import com.jobhunt.sourcing.posting.Normalization;

/** Company-name matching as dedupe does it (AD-17), for other modules' exact company rules. */
public final class CompanyNames {

	private CompanyNames() {
	}

	/**
	 * The normalized name: lower case, accents and punctuation dropped, whitespace collapsed and trailing legal
	 * suffixes (Inc, Ltd, Pvt Ltd…) removed. "Example Tech Pvt. Ltd" and "example tech" are equal.
	 */
	public static String normalize(String company) {
		return Normalization.company(company);
	}

}
