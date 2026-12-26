package com.policytrace.auth;

import static com.policytrace.IntegrationTest.BROKER_EMAIL;
import static com.policytrace.IntegrationTest.BROKER_PASSWORD;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;

import com.policytrace.IntegrationTest;

/** The browser flow over real HTTP: get the CSRF cookie, log in, use the session cookie. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@IntegrationTest
class LoginCookieFlowTest {

	@LocalServerPort
	int port;

	final HttpClient http = HttpClient.newHttpClient();

	@Test
	void browserStyleLoginSetsSafeCookies() throws Exception {
		HttpResponse<String> first = send(HttpRequest.newBuilder(url("/api/auth/me")).GET());
		assertThat(first.statusCode()).isEqualTo(401);
		String csrfCookie = cookie(first, "XSRF-TOKEN").orElseThrow();
		assertThat(csrfCookie).doesNotContainIgnoringCase("HttpOnly");
		String csrfToken = value(csrfCookie);

		HttpResponse<String> login = send(HttpRequest.newBuilder(url("/api/auth/login"))
			.header("Content-Type", "application/json")
			.header("X-XSRF-TOKEN", csrfToken)
			.header("Cookie", "XSRF-TOKEN=" + csrfToken)
			.POST(HttpRequest.BodyPublishers.ofString(
					"{\"email\":\"" + BROKER_EMAIL + "\",\"password\":\"" + BROKER_PASSWORD + "\"}")));
		assertThat(login.statusCode()).isEqualTo(200);
		String sessionCookie = cookie(login, "PT_SESSION").orElseThrow();
		assertThat(sessionCookie).containsIgnoringCase("HttpOnly")
			.containsIgnoringCase("Secure")
			.containsIgnoringCase("SameSite=Lax");

		HttpResponse<String> me = send(HttpRequest.newBuilder(url("/api/auth/me"))
			.header("Cookie", "PT_SESSION=" + value(sessionCookie))
			.GET());
		assertThat(me.statusCode()).isEqualTo(200);
		assertThat(me.body()).contains("\"role\":\"BROKER\"");
	}

	private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
		return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
	}

	private URI url(String path) {
		return URI.create("http://localhost:" + port + path);
	}

	private static Optional<String> cookie(HttpResponse<?> response, String name) {
		List<String> cookies = response.headers().allValues("Set-Cookie");
		return cookies.stream().filter(c -> c.startsWith(name + "=")).findFirst();
	}

	private static String value(String setCookie) {
		return setCookie.substring(setCookie.indexOf('=') + 1, setCookie.indexOf(';'));
	}

}
