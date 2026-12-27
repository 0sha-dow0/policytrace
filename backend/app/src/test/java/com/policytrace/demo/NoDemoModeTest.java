package com.policytrace.demo;

import static com.policytrace.Story.error;
import static com.policytrace.Story.ok;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import com.policytrace.IntegrationTest;
import com.policytrace.TestBrowser;
import com.policytrace.auth.Role;
import com.policytrace.auth.UserAccount;
import com.policytrace.auth.UserAccountRepository;

/** Nothing may be deleted on a server with real work on it. */
@IntegrationTest
@TestPropertySource(properties = { "DEMO_MODE=false", "app.demo.load-at-start=true" })
@DirtiesContext
class NoDemoModeTest {

	@LocalServerPort
	int port;

	@Test
	void theResetDoesNotExist(@Autowired UserAccountRepository users, @Autowired PasswordEncoder encoder) {
		users.save(new UserAccount("someone@policytrace.example", encoder.encode("made-up"), Role.BROKER, null));
		TestBrowser broker = new TestBrowser(port);

		assertThat(ok(broker.login("someone@policytrace.example", "made-up")).get("demoMode").booleanValue()).isFalse();
		error(broker.post("/api/demo/reset", null), 404, "NOT_FOUND");
		assertThat(ok(broker.get("/api/policies"))).isEmpty();
	}

}
