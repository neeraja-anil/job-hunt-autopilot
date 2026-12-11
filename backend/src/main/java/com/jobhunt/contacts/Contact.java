package com.jobhunt.contacts;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One hiring contact of a posting. At least one of name, role, profile link, email and phone is set. Phones are
 * stored and shown as plain text, never as {@code tel:} or WhatsApp links (AD-20).
 * @param sourceName the source that published it; {@code null} unless {@link ContactOrigin#PUBLISHED}
 * @param profileUrl an {@code https://} link to the person's profile; {@code null} when none
 * @param email lower-cased; {@code null} when none
 * @param phone digits with an optional leading {@code +}; {@code null} when none
 */
public record Contact(UUID id, UUID postingId, ContactOrigin origin, String sourceName, String name, String role,
		String profileUrl, String email, String phone, Instant createdAt, Instant updatedAt) {

	public Contact {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(postingId, "postingId");
		Objects.requireNonNull(origin, "origin");
		Objects.requireNonNull(createdAt, "createdAt");
		Objects.requireNonNull(updatedAt, "updatedAt");
	}

}
