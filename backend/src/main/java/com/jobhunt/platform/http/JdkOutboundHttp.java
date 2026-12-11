package com.jobhunt.platform.http;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.springframework.stereotype.Component;

/**
 * {@link OutboundHttp} on the JDK {@link HttpClient}. Automatic redirects are disabled; this class follows them
 * itself so that every hop is checked against {@link AssistedSiteDenylist} before a connection is opened. Each
 * request's body is capped at {@link #MAX_BODY_BYTES} and the whole exchange, body included, must finish within
 * {@link #REQUEST_DEADLINE}.
 */
@Component
public class JdkOutboundHttp implements OutboundHttp, AutoCloseable {

	static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);

	/** Time allowed until response headers arrive. */
	static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);

	/** Time allowed for one request from send to the last body byte. */
	static final Duration REQUEST_DEADLINE = Duration.ofSeconds(60);

	static final long MAX_BODY_BYTES = 10L * 1024 * 1024;

	static final String USER_AGENT = "job-hunt-autopilot/0.1 (personal job search; local use)";

	private static final Set<Integer> REDIRECT_STATUSES = Set.of(301, 302, 303, 307, 308);

	/** Credentials never follow a redirect to a different scheme, host or port. */
	private static final Set<String> CREDENTIAL_HEADERS = Set.of("authorization", "cookie", "proxy-authorization");

	private final HttpClient client;

	private final long maxBodyBytes;

	private final Duration deadline;

	public JdkOutboundHttp() {
		this(HttpClient.newBuilder()
			.followRedirects(HttpClient.Redirect.NEVER)
			.connectTimeout(CONNECT_TIMEOUT)
			.build());
	}

	JdkOutboundHttp(HttpClient client) {
		this(client, MAX_BODY_BYTES, REQUEST_DEADLINE);
	}

	JdkOutboundHttp(HttpClient client, long maxBodyBytes, Duration deadline) {
		if (client.followRedirects() != HttpClient.Redirect.NEVER) {
			throw new IllegalArgumentException("HttpClient must not follow redirects itself (Redirect.NEVER)");
		}
		this.client = client;
		this.maxBodyBytes = maxBodyBytes;
		this.deadline = Objects.requireNonNull(deadline, "deadline");
	}

	@Override
	public void close() {
		client.close();
	}

	@Override
	public OutboundResponse get(URI uri, Map<String, String> headers) {
		URI current = uri;
		Map<String, String> currentHeaders = headers;
		for (int redirects = 0;; redirects++) {
			requireFetchable(current);
			HttpResponse<byte[]> response = send(current, currentHeaders);
			String location = response.headers().firstValue("location").orElse(null);
			if (!REDIRECT_STATUSES.contains(response.statusCode()) || location == null) {
				return toResponse(current, response);
			}
			if (redirects == MAX_REDIRECTS) {
				throw new TooManyRedirectsException(uri, redirects + 1);
			}
			URI next = resolve(current, location);
			if (!credentialsMayFollow(current, next)) {
				currentHeaders = withoutCredentials(currentHeaders);
			}
			current = next;
		}
	}

	/** The checks every request and redirect hop must pass; shared with test fakes. */
	static void requireFetchable(URI uri) {
		String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
		if (!scheme.equals("http") && !scheme.equals("https")) {
			throw new OutboundHttpException("Only http and https URLs can be fetched: " + uri);
		}
		if (uri.getHost() == null || uri.getHost().isBlank()) {
			throw new OutboundHttpException("URL has no valid host: " + uri);
		}
		AssistedSiteDenylist.requireAllowed(uri);
	}

	private HttpResponse<byte[]> send(URI uri, Map<String, String> headers) {
		HttpRequest request;
		try {
			HttpRequest.Builder builder = HttpRequest.newBuilder(uri).GET().timeout(REQUEST_TIMEOUT);
			builder.header("User-Agent", USER_AGENT);
			headers.forEach(builder::setHeader);
			request = builder.build();
		}
		catch (IllegalArgumentException ex) {
			throw new OutboundHttpException("GET " + uri + " is not a valid request: " + ex.getMessage(), ex);
		}
		CompletableFuture<HttpResponse<byte[]>> exchange = client.sendAsync(request,
				info -> new CappedBodySubscriber(maxBodyBytes));
		try {
			return exchange.get(deadline.toMillis(), TimeUnit.MILLISECONDS);
		}
		catch (TimeoutException ex) {
			exchange.cancel(true);
			throw new OutboundHttpException("GET " + uri + " did not complete within " + deadline, ex);
		}
		catch (InterruptedException ex) {
			exchange.cancel(true);
			Thread.currentThread().interrupt();
			throw new OutboundHttpException("GET " + uri + " was interrupted", ex);
		}
		catch (ExecutionException ex) {
			Throwable cause = ex.getCause() == null ? ex : ex.getCause();
			throw new OutboundHttpException("GET " + uri + " failed: " + cause.getMessage(), cause);
		}
	}

	private static URI resolve(URI current, String location) {
		try {
			return current.resolve(location.trim());
		}
		catch (IllegalArgumentException ex) {
			throw new OutboundHttpException("Invalid redirect location '" + location + "' from " + current, ex);
		}
	}

	/** Credentials follow a redirect only when scheme, host and effective port are all unchanged. */
	static boolean credentialsMayFollow(URI a, URI b) {
		return a.getScheme() != null && a.getScheme().equalsIgnoreCase(b.getScheme()) && a.getHost() != null
				&& a.getHost().equalsIgnoreCase(b.getHost()) && effectivePort(a) == effectivePort(b);
	}

	private static int effectivePort(URI uri) {
		if (uri.getPort() != -1) {
			return uri.getPort();
		}
		return "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
	}

	static Map<String, String> withoutCredentials(Map<String, String> headers) {
		Map<String, String> kept = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
		headers.forEach((name, value) -> {
			if (!CREDENTIAL_HEADERS.contains(name.toLowerCase(Locale.ROOT))) {
				kept.put(name, value);
			}
		});
		return kept;
	}

	private static OutboundResponse toResponse(URI uri, HttpResponse<byte[]> response) {
		Map<String, List<String>> headers = new TreeMap<>();
		response.headers().map().forEach((name, values) -> headers.put(name.toLowerCase(Locale.ROOT), values));
		return new OutboundResponse(uri, response.statusCode(), headers, response.body());
	}

	/** Collects the body, failing the exchange as soon as it grows past the cap. */
	private static final class CappedBodySubscriber implements HttpResponse.BodySubscriber<byte[]> {

		private final long maxBytes;

		private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();

		private final CompletableFuture<byte[]> result = new CompletableFuture<>();

		private Flow.Subscription subscription;

		CappedBodySubscriber(long maxBytes) {
			this.maxBytes = maxBytes;
		}

		@Override
		public CompletionStage<byte[]> getBody() {
			return result;
		}

		@Override
		public void onSubscribe(Flow.Subscription subscription) {
			this.subscription = subscription;
			subscription.request(Long.MAX_VALUE);
		}

		@Override
		public void onNext(List<ByteBuffer> items) {
			if (result.isDone()) {
				return;
			}
			for (ByteBuffer item : items) {
				if (buffer.size() + (long) item.remaining() > maxBytes) {
					subscription.cancel();
					result.completeExceptionally(new IOException("response body exceeds " + maxBytes + " bytes"));
					return;
				}
				byte[] chunk = new byte[item.remaining()];
				item.get(chunk);
				buffer.writeBytes(chunk);
			}
		}

		@Override
		public void onError(Throwable throwable) {
			result.completeExceptionally(throwable);
		}

		@Override
		public void onComplete() {
			result.complete(buffer.toByteArray());
		}

	}

}
