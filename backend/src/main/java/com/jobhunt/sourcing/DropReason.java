package com.jobhunt.sourcing;

/** Why a posting is {@link Stage#DROPPED} (AD-16). Stored as text. */
public enum DropReason {

	/** A profile exclusion matched. */
	EXCLUDED,

	/** Its score was below the profile threshold. */
	BELOW_THRESHOLD,

	/** Older than the 24h window when first stored, or returned by a source's baseline collection (AD-4). */
	STALE,

	/** The user dismissed it. */
	USER_DISMISSED

}
