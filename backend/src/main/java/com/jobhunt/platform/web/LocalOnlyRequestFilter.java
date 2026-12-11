package com.jobhunt.platform.web;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Local-only request guard (AD-13). Rejects with 403 {@code ProblemDetail}:
 * <ul>
 * <li>any request whose {@code Host} header host is not {@code localhost} or {@code 127.0.0.1} (blocks DNS
 * rebinding and requests addressed to another interface), and</li>
 * <li>any request other than GET/HEAD whose {@code Origin} header names another host (blocks cross-site form and
 * fetch posts). An opaque {@code Origin: null} also counts as another host.</li>
 * </ul>
 * There is deliberately no CORS configuration.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class LocalOnlyRequestFilter extends OncePerRequestFilter {

	static final Set<String> LOCAL_HOSTS = Set.of("localhost", "127.0.0.1");

	private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD");

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		if (!isLocal(hostOfHostHeader(request.getHeader(HttpHeaders.HOST)))) {
			reject(response, "Requests must be addressed to localhost or 127.0.0.1.");
			return;
		}
		String origin = request.getHeader(HttpHeaders.ORIGIN);
		if (origin != null && !SAFE_METHODS.contains(request.getMethod().toUpperCase(Locale.ROOT))
				&& !isLocal(hostOfOrigin(origin))) {
			reject(response, "Cross-origin requests are not allowed.");
			return;
		}
		chain.doFilter(request, response);
	}

	private static boolean isLocal(String host) {
		return host != null && LOCAL_HOSTS.contains(host.toLowerCase(Locale.ROOT));
	}

	/** {@code "localhost:8080"} → {@code "localhost"}; IPv6 literals keep their brackets. */
	static String hostOfHostHeader(String hostHeader) {
		if (hostHeader == null || hostHeader.isBlank()) {
			return null;
		}
		String value = hostHeader.trim();
		if (value.startsWith("[")) {
			int end = value.indexOf(']');
			return end < 0 ? null : value.substring(0, end + 1);
		}
		int colon = value.indexOf(':');
		return colon < 0 ? value : value.substring(0, colon);
	}

	static String hostOfOrigin(String origin) {
		try {
			return URI.create(origin.trim()).getHost();
		}
		catch (IllegalArgumentException ex) {
			return null;
		}
	}

	private static void reject(HttpServletResponse response, String detail) throws IOException {
		response.setStatus(HttpStatus.FORBIDDEN.value());
		response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
		response.setCharacterEncoding(StandardCharsets.UTF_8.name());
		// Constant strings only, so no JSON escaping is needed and no request data is reflected.
		response.getWriter()
			.write("{\"type\":\"about:blank\",\"title\":\"Forbidden\",\"status\":403,\"detail\":\"" + detail + "\"}");
	}

}
