package com.jobhunt.sourcing;

import java.util.List;

/**
 * The first postings a {@link PostingSearch} found, and how many it found in all.
 * @param postings newest first seen first, then by id; at most the limit asked for
 * @param total every posting the search matched, before the cut
 */
public record PostingPage(List<PostingView> postings, long total) {

	public PostingPage {
		postings = List.copyOf(postings);
	}

}
