package com.jobhunt;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * AD-14: the frontend's API types are generated from {@code frontend/src/api/openapi.json}. This test fails when the
 * backend's OpenAPI document no longer matches that committed snapshot. After an intended API change, regenerate it:
 *
 * <pre>
 * ./mvnw test -Dtest=OpenApiSnapshotTest -Dopenapi.write=true
 * </pre>
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class OpenApiSnapshotTest {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	@LocalServerPort
	private int port;

	@Test
	void openApiDocumentMatchesTheCommittedSnapshot() throws Exception {
		JsonNode actual = currentDocument();
		Path snapshot = Path.of(System.getProperty("openapi.snapshot", "../frontend/src/api/openapi.json"));

		if (Boolean.getBoolean("openapi.write")) {
			Files.createDirectories(snapshot.toAbsolutePath().getParent());
			Files.writeString(snapshot, JSON.writerWithDefaultPrettyPrinter().writeValueAsString(actual) + "\n");
			return;
		}

		assertThat(snapshot).as("OpenAPI snapshot %s is missing; run with -Dopenapi.write=true", snapshot).exists();
		JsonNode committed = JSON.readTree(Files.readString(snapshot));
		assertThat(actual).as("""
				The API changed but %s was not regenerated. Run:
				  ./mvnw test -Dtest=OpenApiSnapshotTest -Dopenapi.write=true
				then rebuild the frontend (npm run build) and commit the snapshot.""", snapshot).isEqualTo(committed);
	}

	private JsonNode currentDocument() throws IOException, InterruptedException {
		HttpResponse<String> response = HttpClient.newHttpClient()
			.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/v3/api-docs")).GET().build(),
					HttpResponse.BodyHandlers.ofString());
		assertThat(response.statusCode()).isEqualTo(200);
		ObjectNode document = (ObjectNode) JSON.readTree(response.body());
		// The generated server URL carries the random test port; it is not part of the API contract.
		document.remove("servers");
		return document;
	}

}
