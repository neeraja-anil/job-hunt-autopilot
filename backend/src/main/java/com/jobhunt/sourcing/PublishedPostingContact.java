package com.jobhunt.sourcing;

import java.util.Objects;

/**
 * A contact a source published for a posting in a structured place, such as Infopark's company card (AD-2, AD-20).
 * @param sourceName the source that published it
 * @param value the normalized value: a lower-cased email, or a phone of digits with an optional leading {@code +}
 */
public record PublishedPostingContact(String sourceName, ContactKind kind, String value) {

	public PublishedPostingContact {
		Objects.requireNonNull(sourceName, "sourceName");
		Objects.requireNonNull(kind, "kind");
		Objects.requireNonNull(value, "value");
	}

}
