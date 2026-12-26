package com.policytrace.auth;

import static com.policytrace.IntegrationTest.BROKER_EMAIL;
import static com.policytrace.IntegrationTest.BROKER_PASSWORD;
import static com.policytrace.IntegrationTest.POLICYHOLDER_EMAIL;
import static com.policytrace.IntegrationTest.POLICYHOLDER_PASSWORD;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.boot.test.web.server.LocalServerPort;

import com.policytrace.IntegrationTest;
import com.policytrace.TestBrowser;

/** The login flow as a browser sees it, with real cookies over real HTTP. */
@IntegrationTest
class LoginCookieFlowTest {

	@LocalServerPort
	int port;

	TestBrowser browser;

	@BeforeEach
	void openBrowser() {
		browser = new TestBrowser(port);
	}

	@Test
	void theFirstCallGivesAReadableCsrfCookieAndNoSession() {
		HttpResponse<String> first = browser.get("/api/auth/me");

		assertThat(first.statusCode()).isEqualTo(401);
		assertThat(TestBrowser.setCookieHeader(first, "XSRF-TOKEN")).doesNotContainIgnoringCase("HttpOnly")
			.containsIgnoringCase("Secure")
			.containsIgnoringCase("SameSite=Lax")
			.containsIgnoringCase("Path=/");
		assertThat(browser.cookie("PT_SESSION")).as("no session before login").isNull();
	}

	@Test
	void loginSetsASafeSessionCookie() {
		HttpResponse<String> login = browser.login(BROKER_EMAIL, BROKER_PASSWORD);

		assertThat(login.statusCode()).isEqualTo(200);
		assertThat(TestBrowser.setCookieHeader(login, "PT_SESSION")).containsIgnoringCase("HttpOnly")
			.containsIgnoringCase("Secure")
			.containsIgnoringCase("SameSite=Lax")
			.containsIgnoringCase("Path=/;");
		assertThat(browser.get("/api/auth/me").body()).isEqualTo(login.body()).contains("\"role\":\"BROKER\"");
	}

	@Test
	void aFailedLoginStartsNoSession() {
		assertThat(browser.login(BROKER_EMAIL, "not-the-password").statusCode()).isEqualTo(401);

		assertThat(browser.cookie("PT_SESSION")).isNull();
	}

	@Test
	void theSessionIdChangesOnLoginAndTheOldOneStopsWorking() {
		browser.login(BROKER_EMAIL, BROKER_PASSWORD);
		String before = browser.cookie("PT_SESSION");

		HttpResponse<String> second = browser.login(POLICYHOLDER_EMAIL, POLICYHOLDER_PASSWORD);

		assertThat(second.statusCode()).isEqualTo(200);
		assertThat(browser.cookie("PT_SESSION")).isNotNull().isNotEqualTo(before);
		assertThat(browser.get("/api/auth/me").body()).contains(POLICYHOLDER_EMAIL);

		TestBrowser attacker = new TestBrowser(port);
		attacker.setCookie("PT_SESSION", before);
		assertThat(attacker.get("/api/auth/me").statusCode()).isEqualTo(401);
	}

	@Test
	void aMadeUpSessionIdIsNotAccepted() {
		browser.setCookie("PT_SESSION", "CHOSEN-BY-AN-ATTACKER");

		assertThat(browser.get("/api/auth/me").statusCode()).isEqualTo(401);
		assertThat(browser.login(BROKER_EMAIL, BROKER_PASSWORD).statusCode()).isEqualTo(200);
		assertThat(browser.cookie("PT_SESSION")).isNotEqualTo("CHOSEN-BY-AN-ATTACKER");
	}

	@Test
	void logoutThenLoginAgainWorks() {
		browser.login(BROKER_EMAIL, BROKER_PASSWORD);
		String oldSession = browser.cookie("PT_SESSION");
		String oldCsrf = browser.cookie("XSRF-TOKEN");

		assertThat(browser.post("/api/auth/logout", null).statusCode()).isEqualTo(204);
		assertThat(browser.cookie("PT_SESSION")).isNull();
		assertThat(browser.cookie("XSRF-TOKEN")).as("logout clears the token").isNull();

		assertThat(browser.get("/api/auth/me").statusCode()).isEqualTo(401);
		assertThat(browser.cookie("XSRF-TOKEN")).as("the next GET brings a new token").isNotNull()
			.isNotEqualTo(oldCsrf);

		assertThat(browser.login(POLICYHOLDER_EMAIL, POLICYHOLDER_PASSWORD).statusCode()).isEqualTo(200);
		assertThat(browser.cookie("PT_SESSION")).isNotEqualTo(oldSession);
		assertThat(browser.get("/api/auth/me").body()).contains("Rosewood Bakery");
	}

	@Test
	void logoutWithoutASessionIsHarmless() {
		browser.get("/api/auth/me");

		assertThat(browser.post("/api/auth/logout", null).statusCode()).isEqualTo(204);
	}

	@Test
	void aPostRefusedForItsCsrfTokenCanBeRetriedAfterOneGet() {
		HttpResponse<String> refused = browser.post("/api/auth/logout", null);
		assertThat(refused.statusCode()).isEqualTo(403);
		assertThat(refused.body()).contains("CSRF_TOKEN_INVALID");

		browser.get("/api/auth/me");

		assertThat(browser.post("/api/auth/logout", null).statusCode()).isEqualTo(204);
	}

}
