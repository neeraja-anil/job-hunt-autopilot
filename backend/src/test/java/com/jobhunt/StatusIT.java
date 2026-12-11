package com.jobhunt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.SocketException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** End to end against a real Postgres 18.6 (Testcontainers) and the real embedded server. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class StatusIT {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final HttpClient client = HttpClient.newHttpClient();

	@LocalServerPort
	private int port;

	@Test
	void reportsTheDatabaseUp() throws Exception {
		HttpResponse<String> response = send(HttpRequest.newBuilder(uri("/api/platform/status")).GET());

		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
				type -> assertThat(type).startsWith("application/json"));
		JsonNode body = JSON.readTree(response.body());
		assertThat(body.get("database").asString()).isEqualTo("UP");
		assertThat(body.get("profile").asString()).isEqualTo("default");
	}

	@Test
	void rejectsAForeignHostHeaderWith403ProblemDetail() throws IOException {
		String response = rawRequest("GET /api/platform/status HTTP/1.1\r\nHost: 192.168.1.5:8080\r\n"
				+ "Connection: close\r\n\r\n");

		assertThat(response).startsWith("HTTP/1.1 403");
		assertThat(response).containsIgnoringCase("Content-Type: application/problem+json");
		assertThat(response).contains("\"status\":403");
	}

	@Test
	void rejectsAForeignOriginPostWith403() throws Exception {
		HttpResponse<String> response = send(HttpRequest.newBuilder(uri("/api/platform/status"))
			.header("Origin", "https://evil.example")
			.POST(HttpRequest.BodyPublishers.noBody()));

		assertThat(response.statusCode()).isEqualTo(403);
		assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json;charset=UTF-8");
	}

	@Test
	void letsALocalOriginPostThroughTheGuard() throws Exception {
		HttpResponse<String> response = send(HttpRequest.newBuilder(uri("/api/platform/status"))
			.header("Origin", "http://localhost:5173")
			.POST(HttpRequest.BodyPublishers.noBody()));

		// Past the guard, MVC answers: the status endpoint is GET only.
		assertThat(response.statusCode()).isEqualTo(405);
		assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
				type -> assertThat(type).startsWith("application/problem+json"));
	}

	@Test
	void sendsNoCorsHeaders() throws Exception {
		HttpResponse<String> response = send(HttpRequest.newBuilder(uri("/api/platform/status"))
			.header("Origin", "http://localhost:5173")
			.GET());

		assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
	}

	@Test
	void answersErrorsWithProblemDetails() throws Exception {
		HttpResponse<String> response = send(HttpRequest.newBuilder(uri("/api/platform/nope")).GET());

		assertThat(response.statusCode()).isEqualTo(404);
		assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
				type -> assertThat(type).startsWith("application/problem+json"));
	}

	@Test
	void isNotReachableOnANonLoopbackInterface() throws SocketException {
		Optional<InetAddress> external = NetworkInterface.networkInterfaces()
			.filter(StatusIT::isUp)
			.flatMap(NetworkInterface::inetAddresses)
			.filter(address -> !address.isLoopbackAddress() && !address.isLinkLocalAddress())
			.findFirst();
		assumeTrue(external.isPresent(), "no non-loopback interface address on this machine");

		assertThatThrownBy(() -> {
			try (Socket socket = new Socket()) {
				socket.connect(new InetSocketAddress(external.get(), port), 2_000);
			}
		}).as("server.address must keep the app on loopback").isInstanceOf(ConnectException.class);
	}

	private static boolean isUp(NetworkInterface networkInterface) {
		try {
			return networkInterface.isUp();
		}
		catch (SocketException ex) {
			return false;
		}
	}

	private URI uri(String path) {
		return URI.create("http://localhost:" + port + path);
	}

	private HttpResponse<String> send(HttpRequest.Builder request) throws IOException, InterruptedException {
		return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
	}

	/** The JDK client cannot set Host, so write the request by hand. */
	private String rawRequest(String request) throws IOException {
		try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), port)) {
			OutputStream out = socket.getOutputStream();
			out.write(request.getBytes(StandardCharsets.US_ASCII));
			out.flush();
			InputStream in = socket.getInputStream();
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

}
