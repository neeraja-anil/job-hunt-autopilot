package com.jobhunt.platform.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;

import jakarta.servlet.ServletException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class LocalOnlyRequestFilterTest {

	private final LocalOnlyRequestFilter filter = new LocalOnlyRequestFilter();

	@ParameterizedTest
	@ValueSource(strings = { "localhost", "localhost:8080", "127.0.0.1", "127.0.0.1:8080", "LOCALHOST:5173" })
	void passesLocalHostHeaders(String host) throws Exception {
		assertPasses(request("GET", host, null));
	}

	@ParameterizedTest
	@ValueSource(strings = { "192.168.1.5:8080", "192.168.1.5", "evil", "evil.example:8080", "localhost.evil.example",
			"127.0.0.1.nip.io:8080", "[::1]:8080", "0.0.0.0:8080", " " })
	void rejectsForeignHostHeaders(String host) throws Exception {
		assertForbidden(request("GET", host, null));
	}

	@Test
	void rejectsAMissingHostHeader() throws Exception {
		assertForbidden(request("GET", null, null));
	}

	@ParameterizedTest
	@ValueSource(strings = { "POST", "PUT", "PATCH", "DELETE" })
	void rejectsStateChangingRequestsFromAForeignOrigin(String method) throws Exception {
		assertForbidden(request(method, "localhost:8080", "https://evil.example"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "null", "not a url", "https://localhost.evil.example", "http://192.168.1.5:8080" })
	void rejectsStateChangingRequestsFromOpaqueOrLookAlikeOrigins(String origin) throws Exception {
		assertForbidden(request("POST", "localhost:8080", origin));
	}

	@ParameterizedTest
	@ValueSource(strings = { "http://localhost:5173", "http://localhost:8080", "http://127.0.0.1:8080" })
	void passesStateChangingRequestsFromALocalOrigin(String origin) throws Exception {
		assertPasses(request("POST", "localhost:8080", origin));
	}

	@Test
	void passesStateChangingRequestsWithoutAnOrigin() throws Exception {
		assertPasses(request("POST", "localhost:8080", null));
	}

	@ParameterizedTest
	@ValueSource(strings = { "GET", "HEAD" })
	void ignoresOriginOnSafeMethods(String method) throws Exception {
		assertPasses(request(method, "localhost:8080", "https://evil.example"));
	}

	private static MockHttpServletRequest request(String method, String host, String origin) {
		MockHttpServletRequest request = new MockHttpServletRequest(method, "/api/platform/status");
		if (host != null) {
			request.addHeader("Host", host);
		}
		if (origin != null) {
			request.addHeader("Origin", origin);
		}
		return request;
	}

	private void assertPasses(MockHttpServletRequest request) throws ServletException, IOException {
		MockHttpServletResponse response = new MockHttpServletResponse();
		MockFilterChain chain = new MockFilterChain();

		filter.doFilter(request, response, chain);

		assertThat(chain.getRequest()).as("request reached the rest of the chain").isSameAs(request);
		assertThat(response.getStatus()).isEqualTo(200);
	}

	private void assertForbidden(MockHttpServletRequest request) throws ServletException, IOException {
		MockHttpServletResponse response = new MockHttpServletResponse();
		MockFilterChain chain = new MockFilterChain();

		filter.doFilter(request, response, chain);

		assertThat(chain.getRequest()).as("request was stopped by the guard").isNull();
		assertThat(response.getStatus()).isEqualTo(403);
		assertThat(response.getContentType()).startsWith("application/problem+json");
		assertThat(response.getContentAsString()).contains("\"status\":403").contains("\"title\":\"Forbidden\"");
	}

}
