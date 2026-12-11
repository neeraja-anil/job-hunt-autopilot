package com.jobhunt.sourcing.source;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class SourceJsonTest {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	@Test
	void textDropsC0ControlsButKeepsTabAndLineBreaks() {
		JsonNode job = JSON.readTree("{\"title\": \"Java\\u0000 Dev\\u0007eloper\\u001f\", "
				+ "\"description\": \"a\\tb\\nc\\r\\nd\\u000be\", \"nul\": \"\\u0000\\u0001 \"}");

		assertThat(SourceJson.text(job, "title")).isEqualTo("Java Developer");
		assertThat(SourceJson.text(job, "description")).isEqualTo("a\tb\nc\r\nde");
		assertThat(SourceJson.text(job, "nul")).as("nothing but controls and spaces").isNull();
	}

	@Test
	void textReadsNumbersAndIgnoresOtherShapes() {
		JsonNode job = JSON.readTree("{\"id\": 158413, \"blank\": \"  \", \"list\": [\"x\"], \"none\": null}");

		assertThat(SourceJson.text(job, "id")).isEqualTo("158413");
		assertThat(SourceJson.text(job, "blank")).isNull();
		assertThat(SourceJson.text(job, "list")).isNull();
		assertThat(SourceJson.text(job, "none")).isNull();
		assertThat(SourceJson.text(job, "missing")).isNull();
	}

}
