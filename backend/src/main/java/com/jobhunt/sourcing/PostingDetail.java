package com.jobhunt.sourcing;

import java.util.Objects;

/**
 * One posting with its description, for the posting detail page.
 * @param description the full description as plain text; {@code null} when only a preliminary score is possible
 */
public record PostingDetail(PostingView posting, String description) {

	public PostingDetail {
		Objects.requireNonNull(posting, "posting");
	}

}
