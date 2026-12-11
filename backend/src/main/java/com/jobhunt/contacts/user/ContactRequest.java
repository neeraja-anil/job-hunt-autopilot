package com.jobhunt.contacts.user;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A contact the user enters or edits. Blank fields count as absent; at least one field is required.
 * @param profileUrl must start with {@code https://} when given
 * @param email must be a valid address when given; stored lower-cased
 * @param phone stored as its digits, with a leading {@code +} when typed with one
 */
record ContactRequest(
		@Schema(types = { "string", "null" }, maxLength = ContactInput.MAX_TEXT, example = "Anu") String name,
		@Schema(types = { "string", "null" }, maxLength = ContactInput.MAX_TEXT, example = "TA Lead") String role,
		@Schema(types = { "string", "null" }, maxLength = ContactInput.MAX_URL,
				example = "https://www.linkedin.com/in/anu") String profileUrl,
		@Schema(types = { "string", "null" }, maxLength = ContactInput.MAX_EMAIL,
				example = "anu@example.com") String email,
		@Schema(types = { "string", "null" }, maxLength = ContactInput.MAX_TEXT, example = "+91 98470 12345") String phone) {
}
