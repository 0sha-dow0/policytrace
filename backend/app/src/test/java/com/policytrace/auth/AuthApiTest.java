package com.policytrace.auth;

import static com.policytrace.IntegrationTest.BROKER_EMAIL;
import static com.policytrace.IntegrationTest.BROKER_PASSWORD;
import static com.policytrace.IntegrationTest.POLICYHOLDER_EMAIL;
import static com.policytrace.IntegrationTest.POLICYHOLDER_PASSWORD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

import com.policytrace.IntegrationTest;

@SpringBootTest
@AutoConfigureMockMvc
@IntegrationTest
class AuthApiTest {

	@Autowired
	MockMvc mvc;

	@Autowired
	JdbcTemplate jdbc;

	@Test
	void loginWithTheRightPasswordStartsASession() throws Exception {
		MockHttpSession session = login(BROKER_EMAIL, BROKER_PASSWORD);

		mvc.perform(get("/api/auth/me").session(session))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.email").value(BROKER_EMAIL))
			.andExpect(jsonPath("$.role").value("BROKER"));
	}

	@Test
	void policyholderSeesTheirBusinessName() throws Exception {
		MockHttpSession session = login(POLICYHOLDER_EMAIL, POLICYHOLDER_PASSWORD);

		mvc.perform(get("/api/auth/me").session(session))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.role").value("POLICYHOLDER"))
			.andExpect(jsonPath("$.customerName").value("Rosewood Bakery"));
	}

	@Test
	void emailIsNotCaseSensitive() throws Exception {
		login("  Broker@PolicyTrace.example ", BROKER_PASSWORD);
	}

	@Test
	void wrongPasswordIsRefused() throws Exception {
		mvc.perform(loginRequest(BROKER_EMAIL, "not-the-password").with(csrf()))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("BAD_CREDENTIALS"))
			.andExpect(jsonPath("$.message").value("Email or password is incorrect."));
	}

	@Test
	void unknownEmailGetsTheSameAnswerAsAWrongPassword() throws Exception {
		mvc.perform(loginRequest("nobody@policytrace.example", "whatever").with(csrf()))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("BAD_CREDENTIALS"));
	}

	@Test
	void missingFieldsAreNamed() throws Exception {
		mvc.perform(post("/api/auth/login").with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"email\":\"not-an-email\",\"password\":\"\"}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
			.andExpect(jsonPath("$.fields.email").value("Enter a valid email."))
			.andExpect(jsonPath("$.fields.password").value("Enter your password."));
	}

	@Test
	void meNeedsALogin() throws Exception {
		mvc.perform(get("/api/auth/me"))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
	}

	@Test
	void postWithoutCsrfTokenIsRefused() throws Exception {
		mvc.perform(loginRequest(BROKER_EMAIL, BROKER_PASSWORD))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("CSRF_TOKEN_INVALID"));
	}

	@Test
	void logoutEndsTheSession() throws Exception {
		MockHttpSession session = login(BROKER_EMAIL, BROKER_PASSWORD);

		mvc.perform(post("/api/auth/logout").session(session).with(csrf())).andExpect(status().isNoContent());

		mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isUnauthorized());
	}

	@Test
	void onlyTheBrokerCanReadServerMetrics() throws Exception {
		mvc.perform(get("/api/metrics/jvm.memory.used").session(login(POLICYHOLDER_EMAIL, POLICYHOLDER_PASSWORD)))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("FORBIDDEN"));

		mvc.perform(get("/api/metrics/jvm.memory.used").session(login(BROKER_EMAIL, BROKER_PASSWORD)))
			.andExpect(status().isOk());
	}

	@Test
	void healthIsPublicAndChecksTheDatabase() throws Exception {
		mvc.perform(get("/api/health"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("UP"))
			.andExpect(jsonPath("$.components.database.status").value("UP"));
	}

	@Test
	void unknownApiPathReturnsTheStandardErrorShape() throws Exception {
		mvc.perform(get("/api/no-such-thing").session(login(BROKER_EMAIL, BROKER_PASSWORD)))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"))
			.andExpect(jsonPath("$.fields").isMap());
	}

	@Test
	void flywayCreatedTheTablesInTheirOwnSchema() {
		Integer tables = jdbc.queryForObject("""
				select count(*) from information_schema.tables
				where table_schema = 'policytrace' and table_name in ('customers', 'users')
				""", Integer.class);
		assertThat(tables).isEqualTo(2);
	}

	private MockHttpSession login(String email, String password) throws Exception {
		return (MockHttpSession) mvc.perform(loginRequest(email, password).with(csrf()))
			.andExpect(status().isOk())
			.andReturn()
			.getRequest()
			.getSession(false);
	}

	private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder loginRequest(
			String email, String password) {
		return post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
			.content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}");
	}

}
