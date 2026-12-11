package com.jobhunt.platform.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Exercises {@link JdkOutboundHttp} against a local stub server; no real network. Every non-loopback host is routed
 * through a "trap" proxy that only counts connections, which proves when a request was (or was not) attempted.
 */
class JdkOutboundHttpTest {

	private static final int SMALL_BODY_LIMIT = 1024;

	private HttpServer stub;

	/** A second server on another port, for redirects that change only the port. */
	private HttpServer otherPortStub;

	private final ExecutorService stubThreads = Executors.newCachedThreadPool();

	private final Map<String, AtomicInteger> hits = new ConcurrentHashMap<>();

	private Trap trap;

	private JdkOutboundHttp http;

	@BeforeEach
	void start() throws IOException {
		stub = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		stub.createContext("/", this::handle);
		stub.setExecutor(stubThreads);
		stub.start();
		otherPortStub = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		otherPortStub.createContext("/", this::handle);
		otherPortStub.setExecutor(stubThreads);
		otherPortStub.start();
		trap = new Trap();
		http = new JdkOutboundHttp(newClient());
	}

	@AfterEach
	void stop() throws IOException {
		http.close();
		stub.stop(0);
		otherPortStub.stop(0);
		stubThreads.shutdownNow();
		trap.close();
	}

	private HttpClient newClient() {
		return HttpClient.newBuilder()
			.followRedirects(HttpClient.Redirect.NEVER)
			.proxy(new LoopbackDirectElseTrap(trap.address()))
			.build();
	}

	@Test
	void returnsTheResponseForAnAllowedUrl() {
		OutboundResponse response = http.get(stubUri("/ok"));

		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(response.bodyAsString()).isEqualTo("hello");
		assertThat(response.header("Content-Type")).hasValue("text/plain; charset=utf-8");
		assertThat(response.uri()).isEqualTo(stubUri("/ok"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "https://in.linkedin.com/jobs", "https://www.naukri.com", "https://uk.indeed.co.uk",
			"http://lnkd.in/x" })
	void refusesAssistedHostsBeforeAnySocketOpens(String url) {
		URI uri = URI.create(url);

		assertThatThrownBy(() -> http.get(uri)).isInstanceOfSatisfying(AssistedSiteBlockedException.class,
				ex -> assertThat(ex.host()).isEqualTo(uri.getHost()));
		assertThat(trap.connections()).isZero();
	}

	@Test
	void refusesARedirectIntoAnAssistedSiteAtThatHop() {
		assertThatThrownBy(() -> http.get(stubUri("/to-lnkd")))
			.isInstanceOfSatisfying(AssistedSiteBlockedException.class,
					ex -> assertThat(ex.host()).isEqualTo("lnkd.in"));
		assertThat(hits("/to-lnkd")).isEqualTo(1);
		assertThat(trap.connections()).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = { "https://notlinkedin.com/", "https://linkedin.com.evil.io/jobs" })
	void allowsLookAlikeHosts(String url) {
		// The trap proxy drops the connection, so the request fails, but only after it was really attempted.
		assertThatThrownBy(() -> http.get(URI.create(url))).isInstanceOf(OutboundHttpException.class)
			.isNotInstanceOf(AssistedSiteBlockedException.class);
		assertThat(trap.connections()).isPositive();
	}

	@Test
	void followsUpToFiveRedirects() {
		OutboundResponse response = http.get(stubUri("/chain/5"));

		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(response.bodyAsString()).isEqualTo("end");
		assertThat(response.uri()).isEqualTo(stubUri("/chain/0"));
	}

	@Test
	void stopsAfterMoreThanFiveRedirects() {
		assertThatThrownBy(() -> http.get(stubUri("/chain/6"))).isInstanceOf(TooManyRedirectsException.class);
		assertThat(hits("/chain/0")).isZero();
	}

	@Test
	void stopsARedirectLoop() {
		assertThatThrownBy(() -> http.get(stubUri("/loop"))).isInstanceOf(TooManyRedirectsException.class);
		assertThat(hits("/loop")).isEqualTo(OutboundHttp.MAX_REDIRECTS + 1);
	}

	@Test
	void resolvesRelativeRedirects() {
		assertThat(http.get(stubUri("/relative")).bodyAsString()).isEqualTo("hello");
	}

	@Test
	void returnsARedirectWithoutLocationAsIs() {
		assertThat(http.get(stubUri("/no-location")).statusCode()).isEqualTo(302);
	}

	@Test
	void refusesNonHttpSchemes() {
		assertThatThrownBy(() -> http.get(URI.create("file:///etc/passwd"))).isInstanceOf(OutboundHttpException.class)
			.hasMessageContaining("http and https");
		assertThatThrownBy(() -> http.get(stubUri("/to-ftp"))).isInstanceOf(OutboundHttpException.class)
			.hasMessageContaining("http and https");
		assertThat(trap.connections()).isZero();
	}

	/**
	 * The JDK client only ever sends {@code Proxy-Authorization} to a proxy, never to the origin, so on the wire
	 * it reads "none" even on a same-origin hop; {@link #stripsEveryCredentialHeader} pins that it is stripped.
	 */
	@ParameterizedTest
	@CsvSource({ "Authorization, secret", "Cookie, secret", "Proxy-Authorization, none" })
	void keepsCredentialsOnSameOriginRedirectsAndDropsThemOtherwise(String header, String sentOnSameOrigin) {
		Map<String, String> credentials = Map.of(header, "secret");

		assertThat(http.get(stubUri("/same-host/" + header), credentials).bodyAsString()).isEqualTo(sentOnSameOrigin);
		assertThat(http.get(stubUri("/other-host/" + header), credentials).bodyAsString()).isEqualTo("none");
		assertThat(http.get(stubUri("/other-port/" + header), credentials).bodyAsString()).isEqualTo("none");
	}

	@ParameterizedTest
	@ValueSource(strings = { "Authorization", "Cookie", "Proxy-Authorization", "proxy-authorization", "COOKIE" })
	void stripsEveryCredentialHeader(String header) {
		assertThat(JdkOutboundHttp.withoutCredentials(Map.of(header, "secret", "Accept", "application/json")))
			.containsOnlyKeys("Accept");
	}

	@Test
	void credentialsFollowOnlyWhenSchemeHostAndEffectivePortAreUnchanged() {
		assertThat(follows("https://jobs.example/a", "https://jobs.example/b")).isTrue();
		assertThat(follows("https://jobs.example/a", "https://JOBS.example:443/b")).isTrue();
		assertThat(follows("http://jobs.example:80/a", "http://jobs.example/b")).isTrue();
		assertThat(follows("https://jobs.example/a", "http://jobs.example/b")).as("https to http").isFalse();
		assertThat(follows("https://jobs.example/a", "https://jobs.example:8443/b")).as("port change").isFalse();
		assertThat(follows("http://jobs.example/a", "http://jobs.example:8080/b")).as("port change").isFalse();
		assertThat(follows("https://jobs.example/a", "https://api.jobs.example/b")).as("host change").isFalse();
	}

	@Test
	void failsWhenTheBodyExceedsTheCap() {
		try (JdkOutboundHttp limited = new JdkOutboundHttp(newClient(), SMALL_BODY_LIMIT, Duration.ofSeconds(5))) {
			assertThat(limited.get(stubUri("/bytes/" + SMALL_BODY_LIMIT)).body()).hasSize(SMALL_BODY_LIMIT);
			assertThatThrownBy(() -> limited.get(stubUri("/bytes/" + (SMALL_BODY_LIMIT + 1))))
				.isInstanceOf(OutboundHttpException.class)
				.hasMessageContaining("exceeds");
		}
	}

	@Test
	void failsWhenTheBodyStallsPastTheDeadline() {
		try (JdkOutboundHttp limited = new JdkOutboundHttp(newClient(), SMALL_BODY_LIMIT, Duration.ofMillis(300))) {
			long start = System.nanoTime();

			assertThatThrownBy(() -> limited.get(stubUri("/stall"))).isInstanceOf(OutboundHttpException.class)
				.hasMessageContaining("did not complete within");
			assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(3));
		}
	}

	@Test
	void reportsARestrictedHeaderAsOutboundHttpException() {
		assertThatThrownBy(() -> http.get(stubUri("/ok"), Map.of("Connection", "close")))
			.isInstanceOf(OutboundHttpException.class)
			.hasMessageContaining("not a valid request");
		assertThat(hits("/ok")).isZero();
	}

	@Test
	void rejectsAClientThatFollowsRedirectsItself() {
		HttpClient following = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build();

		assertThatThrownBy(() -> new JdkOutboundHttp(following)).isInstanceOf(IllegalArgumentException.class);
	}

	private void handle(HttpExchange exchange) throws IOException {
		String path = exchange.getRequestURI().getPath();
		hits.computeIfAbsent(path, key -> new AtomicInteger()).incrementAndGet();
		switch (path) {
			case "/ok" -> respond(exchange, 200, "hello");
			case "/to-lnkd" -> redirect(exchange, "https://lnkd.in/x");
			case "/loop" -> redirect(exchange, "/loop");
			case "/relative" -> redirect(exchange, "ok");
			case "/to-ftp" -> redirect(exchange, "ftp://example.com/file");
			case "/no-location" -> respond(exchange, 302, "");
			case "/stall" -> {
				exchange.sendResponseHeaders(200, 100);
				exchange.getResponseBody().write(new byte[10]);
				exchange.getResponseBody().flush();
				try {
					Thread.sleep(10_000);
				}
				catch (InterruptedException ex) {
					Thread.currentThread().interrupt();
				}
				exchange.close();
			}
			default -> {
				if (path.startsWith("/same-host/")) {
					redirect(exchange, "/echo/" + lastSegment(path));
				}
				else if (path.startsWith("/other-host/")) {
					redirect(exchange,
							"http://localhost:" + stub.getAddress().getPort() + "/echo/" + lastSegment(path));
				}
				else if (path.startsWith("/other-port/")) {
					redirect(exchange,
							"http://127.0.0.1:" + otherPortStub.getAddress().getPort() + "/echo/" + lastSegment(path));
				}
				else if (path.startsWith("/echo/")) {
					String value = exchange.getRequestHeaders().getFirst(lastSegment(path));
					respond(exchange, 200, value == null ? "none" : value);
				}
				else if (path.startsWith("/bytes/")) {
					respond(exchange, 200, "x".repeat(Integer.parseInt(lastSegment(path))));
				}
				else if (path.startsWith("/chain/")) {
					int remaining = Integer.parseInt(path.substring("/chain/".length()));
					if (remaining == 0) {
						respond(exchange, 200, "end");
					}
					else {
						redirect(exchange, "/chain/" + (remaining - 1));
					}
				}
				else {
					respond(exchange, 404, "not found");
				}
			}
		}
	}

	private static void redirect(HttpExchange exchange, String location) throws IOException {
		exchange.getResponseHeaders().add("Location", location);
		respond(exchange, 302, "");
	}

	private static void respond(HttpExchange exchange, int status, String body) throws IOException {
		byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
		exchange.getResponseHeaders().add("Content-Type", "text/plain; charset=utf-8");
		exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
		if (bytes.length > 0) {
			exchange.getResponseBody().write(bytes);
		}
		exchange.close();
	}

	private static String lastSegment(String path) {
		return path.substring(path.lastIndexOf('/') + 1);
	}

	private static boolean follows(String from, String to) {
		return JdkOutboundHttp.credentialsMayFollow(URI.create(from), URI.create(to));
	}

	private URI stubUri(String path) {
		return URI.create("http://127.0.0.1:" + stub.getAddress().getPort() + path);
	}

	private int hits(String path) {
		AtomicInteger count = hits.get(path);
		return count == null ? 0 : count.get();
	}

	/** Sends loopback hosts direct (the stub) and everything else to the trap. */
	private static final class LoopbackDirectElseTrap extends ProxySelector {

		private static final Set<String> LOOPBACK = Set.of("127.0.0.1", "localhost");

		private final InetSocketAddress trap;

		LoopbackDirectElseTrap(InetSocketAddress trap) {
			this.trap = trap;
		}

		@Override
		public List<Proxy> select(URI uri) {
			return LOOPBACK.contains(uri.getHost()) ? List.of(Proxy.NO_PROXY)
					: List.of(new Proxy(Proxy.Type.HTTP, trap));
		}

		@Override
		public void connectFailed(URI uri, SocketAddress address, IOException ex) {
		}

	}

	/** A "proxy" that counts and immediately drops every connection. */
	private static final class Trap implements AutoCloseable {

		private final ServerSocket socket;

		private final AtomicInteger connections = new AtomicInteger();

		Trap() throws IOException {
			socket = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
			Thread.ofVirtual().start(() -> {
				while (!socket.isClosed()) {
					try (Socket accepted = socket.accept()) {
						connections.incrementAndGet();
					}
					catch (IOException ex) {
						if (!socket.isClosed()) {
							throw new UncheckedIOException(ex);
						}
					}
				}
			});
		}

		InetSocketAddress address() {
			return new InetSocketAddress(InetAddress.getLoopbackAddress(), socket.getLocalPort());
		}

		int connections() {
			return connections.get();
		}

		@Override
		public void close() throws IOException {
			socket.close();
		}

	}

}
