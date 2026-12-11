package com.jobhunt.contacts;

import java.util.Objects;

/**
 * A LinkedIn People search for someone to write to at the posting's company. Built when read, never fetched (AD-9):
 * the user opens it.
 * @param label what the search looks for, such as "Recruiters and HR"
 * @param url the {@code https://www.linkedin.com/search/results/people/} URL
 */
public record PeopleSearchLink(String label, String url) {

	public PeopleSearchLink {
		Objects.requireNonNull(label, "label");
		Objects.requireNonNull(url, "url");
	}

}
