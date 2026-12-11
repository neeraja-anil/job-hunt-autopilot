package com.jobhunt.contacts;

/** Where a contact came from (AD-20). Stored as text. */
public enum ContactOrigin {

	/** Published by a source in a structured place of the posting, such as Infopark's company card. */
	PUBLISHED,

	/** Found by the deterministic regex in the posting's description. */
	EXTRACTED,

	/** Entered by the user. */
	USER

}
