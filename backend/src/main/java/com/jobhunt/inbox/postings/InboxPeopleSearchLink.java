package com.jobhunt.inbox.postings;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A LinkedIn People search for the posting's company, built when read; the app never requests it (AD-9).
 * @param label what it searches for
 * @param url opened by the user, in a new tab
 */
public record InboxPeopleSearchLink(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String label,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String url) {
}
