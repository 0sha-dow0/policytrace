package com.policytrace.auth;

import static com.policytrace.IntegrationTest.BROKER_EMAIL;
import static com.policytrace.IntegrationTest.BROKER_PASSWORD;
import static com.policytrace.IntegrationTest.POLICYHOLDER_EMAIL;
import static com.policytrace.IntegrationTest.POLICYHOLDER_PASSWORD;
import static com.policytrace.RealLogin.csrfCookie;
import static com.policytrace.RealLogin.loginRequest;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayOutputStream;
import java.io.ObjectOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;

import com.policytrace.IntegrationTest;
import com.policytrace.RealLogin;

@IntegrationTest
class AuthApiTest {

	@Autowired
	MockMvc mvc;

	@Test
	void brokerLogsInAndHasNoCustomer() throws Exception {
		MockHttpSession session = login(BROKER_EMAIL, BROKER_PASSWORD);

		mvc.perform(get("/api/auth/me").session(session))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(6))
			.andExpect(jsonPath("$.demoMode").value(true))
			.andExpect(jsonPath("$.id").isNumber())
			.andExpect(jsonPath("$.email").value(BROKER_EMAIL))
			.andExpect(jsonPath("$.role").value("BROKER"))
			.andExpect(jsonPath("$.customerId").isEmpty())
			.andExpect(jsonPath("$.customerName").isEmpty());
	}

	@Test
	void policyholderSeesTheirBusinessName() throws Exception {
		MockHttpSession session = login(POLICYHOLDER_EMAIL, POLICYHOLDER_PASSWORD);

		mvc.perform(get("/api/auth/me").session(session))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.email").value(POLICYHOLDER_EMAIL))
			.andExpect(jsonPath("$.role").value("POLICYHOLDER"))
			.andExpect(jsonPath("$.customerId").isNumber())
			.andExpect(jsonPath("$.customerName").value("Rosewood Bakery"));
	}

	/** The website uses the answer to the login as it is, without asking again. */
	@Test
	void theLoginAnswersLikeMe() throws Exception {
		String login = mvc.perform(loginRequest(BROKER_EMAIL, BROKER_PASSWORD).with(csrfCookie()))
			.andExpect(jsonPath("$.demoMode").value(true))
			.andReturn()
			.getResponse()
			.getContentAsString();

		mvc.perform(get("/api/auth/me").session(login(BROKER_EMAIL, BROKER_PASSWORD)))
			.andExpect(content().json(login, JsonCompareMode.STRICT));
	}

	@Test
	void emailIgnoresCaseAndOuterSpaces() throws Exception {
		login("  Broker@PolicyTrace.example ", BROKER_PASSWORD);
	}

	@Test
	void unknownEmailGetsTheSameAnswerAsAWrongPassword() throws Exception {
		String wrongPassword = refusedLogin(BROKER_EMAIL, "not-the-password");
		String unknownEmail = refusedLogin("nobody@policytrace.example", "not-the-password");

		assertThat(wrongPassword)
			.isEqualTo("{\"code\":\"BAD_CREDENTIALS\",\"message\":\"Email or password is incorrect.\",\"fields\":{}}");
		assertThat(unknownEmail).isEqualTo(wrongPassword);
	}

	@Test
	void aPasswordLongerThanBcryptAllowsIsJustWrong() throws Exception {
		refusedLogin(BROKER_EMAIL, "x".repeat(200));
		refusedLogin("nobody@policytrace.example", "x".repeat(200));
	}

	@Test
	void wrongFieldsAreNamed() throws Exception {
		mvc.perform(loginRequest("not-an-email", "").with(csrfCookie()))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
			.andExpect(jsonPath("$.fields.email").value("Enter a valid email."))
			.andExpect(jsonPath("$.fields.password").value("Enter your password."));
	}

	@Test
	void missingFieldsAreNamed() throws Exception {
		mvc.perform(post("/api/auth/login").with(csrfCookie()).contentType(MediaType.APPLICATION_JSON).content("{}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
			.andExpect(jsonPath("$.fields.email").value("Enter your email."))
			.andExpect(jsonPath("$.fields.password").value("Enter your password."));
	}

	@Test
	void postWithoutCsrfTokenIsRefused() throws Exception {
		mvc.perform(loginRequest(BROKER_EMAIL, BROKER_PASSWORD))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("CSRF_TOKEN_INVALID"));
	}

	@Test
	void theSessionHoldsNoPasswordData() throws Exception {
		MockHttpSession session = login(BROKER_EMAIL, BROKER_PASSWORD);

		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
			for (String name : Collections.list(session.getAttributeNames())) {
				out.writeObject(session.getAttribute(name));
			}
		}
		assertThat(bytes.toString(StandardCharsets.ISO_8859_1)).contains(BROKER_EMAIL)
			.doesNotContain(BROKER_PASSWORD, "{bcrypt}", "$2a$");
	}

	@Test
	void theLoginRequestNeverPrintsThePassword() {
		assertThat(new AuthController.LoginRequest(BROKER_EMAIL, BROKER_PASSWORD).toString()).contains(BROKER_EMAIL)
			.doesNotContain(BROKER_PASSWORD);
	}

	@Test
	void onlyTheBrokerCanReadServerMetrics() throws Exception {
		mvc.perform(get("/api/metrics/jvm.memory.used")).andExpect(status().isUnauthorized());

		mvc.perform(get("/api/metrics/jvm.memory.used").session(login(POLICYHOLDER_EMAIL, POLICYHOLDER_PASSWORD)))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("FORBIDDEN"));

		mvc.perform(get("/api/metrics/jvm.memory.used").session(login(BROKER_EMAIL, BROKER_PASSWORD)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.name").value("jvm.memory.used"));
	}

	@Test
	void healthIsPublicAndChecksTheDatabase() throws Exception {
		mvc.perform(get("/api/health"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("UP"))
			.andExpect(jsonPath("$.components.database.status").value("UP"))
			.andExpect(jsonPath("$.components.database.details").doesNotExist());

		mvc.perform(head("/api/health")).andExpect(status().isOk());
	}

	private MockHttpSession login(String email, String password) throws Exception {
		return RealLogin.login(mvc, email, password);
	}

	private String refusedLogin(String email, String password) throws Exception {
		return mvc.perform(loginRequest(email, password).with(csrfCookie()))
			.andExpect(status().isUnauthorized())
			.andReturn()
			.getResponse()
			.getContentAsString();
	}

}
