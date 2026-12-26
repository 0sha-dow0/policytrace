package com.policytrace.web;

import static com.policytrace.IntegrationTest.BROKER_EMAIL;
import static com.policytrace.IntegrationTest.BROKER_PASSWORD;
import static com.policytrace.IntegrationTest.POLICYHOLDER_EMAIL;
import static com.policytrace.IntegrationTest.POLICYHOLDER_PASSWORD;
import static com.policytrace.RealLogin.csrfCookie;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.policytrace.IntegrationTest;
import com.policytrace.RealLogin;
import com.policytrace.TestBrowser;

/** Every mistake a caller can make gets its own status and the one error body, never a 500. */
@IntegrationTest
class ApiErrorsTest {

	@Autowired
	MockMvc mvc;

	@LocalServerPort
	int port;

	@ParameterizedTest
	@ValueSource(strings = { "", "{", "[]", "null", "{\"email\":{\"a\":1},\"password\":\"x\"}" })
	void aBodyWeCannotReadIs400(String body) throws Exception {
		expectError(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body), csrfCookie(), 400,
				"BAD_REQUEST");
	}

	@Test
	void aHugeBodyIs400() throws Exception {
		String body = "{\"email\":\"a@b.example\",\"password\":\"" + "x".repeat(2_000_000) + "\"}";
		expectError(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body), csrfCookie(), 400,
				"BAD_REQUEST");
	}

	@Test
	void aBadParameterIs400() throws Exception {
		expectError(get("/api/metrics/jvm.memory.used?tag=no-colon"), broker(), 400, "BAD_REQUEST");
	}

	@Test
	void noLoginIs401() throws Exception {
		expectError(get("/api/auth/me"), null, 401, "UNAUTHENTICATED");
		expectError(get("/api/no-such-thing"), null, 401, "UNAUTHENTICATED");
	}

	@Test
	void theWrongRoleIs403() throws Exception {
		expectError(get("/api/metrics/jvm.memory.used"), policyholder(), 403, "FORBIDDEN");
	}

	@Test
	void aMissingCsrfTokenIs403() throws Exception {
		expectError(post("/api/auth/logout"), broker(), 403, "CSRF_TOKEN_INVALID");
	}

	@ParameterizedTest
	@ValueSource(strings = { "/api", "/api/no-such-thing", "/api/metrics/no-such-metric", "/api/health/no-such-part" })
	void anUnknownPathIs404(String path) throws Exception {
		expectError(get(path), broker(), 404, "NOT_FOUND");
	}

	@Test
	void theWrongMethodIs405AndNamesTheRightOne() throws Exception {
		expectError(delete("/api/auth/me").with(csrfCookie()), broker(), 405, "METHOD_NOT_ALLOWED");

		mvc.perform(delete("/api/auth/me").with(csrfCookie()).with(broker())).andExpect(header().string("Allow", "GET"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "text/html", "not a media type" })
	void anAnswerInAnotherFormatIs406(String accept) throws Exception {
		expectError(get("/api/health").header("Accept", accept), null, 406, "NOT_ACCEPTABLE");
	}

	@ParameterizedTest
	@ValueSource(strings = { "text/plain", "not a media type", "application/json;charset=made-up" })
	void aBodyThatIsNotJsonIs415(String contentType) throws Exception {
		expectError(post("/api/auth/login").header("Content-Type", contentType).content("{}"), csrfCookie(), 415,
				"UNSUPPORTED_MEDIA_TYPE");
	}

	/** Refused by Tomcat or by Spring Security's firewall, before our own code runs. */
	@ParameterizedTest
	@ValueSource(strings = { "/api/auth%2Fme", "/api//auth/me", "/api/auth/me;x=1" })
	void aBrokenAddressIs400OverRealHttp(String path) {
		HttpResponse<String> response = new TestBrowser(port).get(path);

		assertThat(response.statusCode()).isEqualTo(400);
		assertThat(response.headers().firstValue("Content-Type").orElseThrow()).startsWith("application/json");
		assertThat(response.body()).contains("\"code\":\"BAD_REQUEST\"").contains("\"fields\":{}");
	}

	@Test
	void openingTheErrorPageDirectlyIs404() {
		HttpResponse<String> response = new TestBrowser(port).get("/error");

		assertThat(response.statusCode()).isEqualTo(404);
		assertThat(response.body()).contains("\"code\":\"NOT_FOUND\"");
	}

	private RequestPostProcessor broker() throws Exception {
		return loggedIn(BROKER_EMAIL, BROKER_PASSWORD);
	}

	private RequestPostProcessor policyholder() throws Exception {
		return loggedIn(POLICYHOLDER_EMAIL, POLICYHOLDER_PASSWORD);
	}

	private RequestPostProcessor loggedIn(String email, String password) throws Exception {
		MockHttpSession session = RealLogin.login(mvc, email, password);
		return request -> {
			request.setSession(session);
			return request;
		};
	}

	private void expectError(MockHttpServletRequestBuilder request, RequestPostProcessor caller, int status,
			String code) throws Exception {
		mvc.perform(caller == null ? request : request.with(caller))
			.andExpect(status().is(status))
			.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
			.andExpect(jsonPath("$.length()").value(3))
			.andExpect(jsonPath("$.code").value(code))
			.andExpect(jsonPath("$.message").isNotEmpty())
			.andExpect(jsonPath("$.fields").isMap());
	}

}
