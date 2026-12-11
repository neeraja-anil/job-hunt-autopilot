package com.jobhunt.sourcing;

/** What a source's posting date means (AD-2), which decides how 24h eligibility reads it (AD-4). */
public enum DateSemantic {

	/** The original publication time. */
	PUBLISHED,

	/** The last-updated time: it says nothing about age, so only {@code first_seen_at} counts. */
	UPDATED,

	/** A calendar date with no time, read as the end of that day in IST. */
	DATE_ONLY

}
