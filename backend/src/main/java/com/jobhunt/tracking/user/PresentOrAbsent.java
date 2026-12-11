package com.jobhunt.tracking.user;

import java.util.Optional;

import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/**
 * A text field whose absence means something: {@code null} when the property is absent, {@link Optional#empty()}
 * when it is JSON {@code null}, otherwise its value. Jackson's own {@code Optional} handling gives an empty one for
 * both.
 */
final class PresentOrAbsent extends ValueDeserializer<Optional<String>> {

	@Override
	public Optional<String> deserialize(JsonParser parser, DeserializationContext context) {
		return Optional.ofNullable(context.readValue(parser, String.class));
	}

	@Override
	public Object getNullValue(DeserializationContext context) {
		return Optional.empty();
	}

	@Override
	public Object getAbsentValue(DeserializationContext context) {
		return null;
	}

}
