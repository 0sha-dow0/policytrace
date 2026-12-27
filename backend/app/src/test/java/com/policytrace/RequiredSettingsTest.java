package com.policytrace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.env.MockEnvironment;

/** Starts the real app with bad settings. It must stop before it touches a database or opens a port. */
@ExtendWith(OutputCaptureExtension.class)
class RequiredSettingsTest {

	static final String SECRET = "do-not-print-me";

	@Test
	void missingDatabaseSettingsAreAllNamedAtOnce(CapturedOutput output) {
		assertStartFails("--DATABASE_URL=", "--DATABASE_USERNAME=", "--DATABASE_PASSWORD=", "--DEMO_MODE=false");

		assertThat(output).contains("APPLICATION FAILED TO START")
			.contains("DATABASE_URL is missing.", "DATABASE_USERNAME is missing.", "DATABASE_PASSWORD is missing.")
			.doesNotContain("DEMO_BROKER_PASSWORD", "Tomcat started");
	}

	@Test
	void missingStripeAndDocusignSettingsAreAllNamedAtOnce(CapturedOutput output) {
		assertStartFails("--APP_URL=", "--STRIPE_SECRET_KEY=", "--STRIPE_WEBHOOK_SECRET=",
				"--DOCUSIGN_INTEGRATION_KEY=", "--DOCUSIGN_USER_ID=", "--DOCUSIGN_ACCOUNT_ID=",
				"--DOCUSIGN_PRIVATE_KEY_BASE64=");

		assertThat(output).contains("APP_URL is missing.", "STRIPE_SECRET_KEY is missing.",
				"STRIPE_WEBHOOK_SECRET is missing.", "DOCUSIGN_INTEGRATION_KEY is missing.",
				"DOCUSIGN_USER_ID is missing.", "DOCUSIGN_ACCOUNT_ID is missing.",
				"DOCUSIGN_PRIVATE_KEY_BASE64 is missing.")
			.doesNotContain("Tomcat started");
	}

	/** Real money must never move, so a live key stops the start. */
	@ParameterizedTest
	@ValueSource(strings = { "sk_live_" + SECRET, "rk_live_" + SECRET, "pk_test_" + SECRET, SECRET })
	void onlyStripeTestKeysAreAccepted(String key, CapturedOutput output) {
		assertStartFails("--STRIPE_SECRET_KEY=" + key);

		assertThat(output)
			.contains("STRIPE_SECRET_KEY must be a test key, which starts with sk_test_ or rk_test_.")
			.doesNotContain("Tomcat started", SECRET);
	}

	@ParameterizedTest
	@ValueSource(strings = { "http://localhost:5173/", "localhost:5173", "https://x.example/app", "ftp://x.example" })
	void theAppAddressMustBeUsableAsItIs(String url, CapturedOutput output) {
		assertStartFails("--APP_URL=" + url);

		assertThat(output).contains("APP_URL must start with http:// or https://").doesNotContain("Tomcat started");
	}

	@Test
	void demoModeNeedsBothPasswords(CapturedOutput output) {
		assertStartFails("--DATABASE_URL=jdbc:postgresql://localhost:1/none", "--DATABASE_USERNAME=someone",
				"--DATABASE_PASSWORD=" + SECRET, "--DEMO_MODE=true", "--DEMO_BROKER_PASSWORD=" + SECRET,
				"--DEMO_POLICYHOLDER_PASSWORD=");

		assertThat(output).contains("DEMO_POLICYHOLDER_PASSWORD is missing. It is required when DEMO_MODE is true.")
			.doesNotContain("DEMO_BROKER_PASSWORD is missing", "Tomcat started", SECRET);
	}

	@ParameterizedTest
	@ValueSource(strings = { "postgresql://user:" + SECRET + "@localhost:1/none",
			"jdbc:postgresql://user:" + SECRET + "@localhost:1/none",
			"jdbc:postgresql://localhost:1/none?user=someone&password=" + SECRET,
			"jdbc:postgresql://localhost:1/none?PassWord=" + SECRET + "&sslmode=require" })
	void aPasswordInsideTheAddressIsRefusedAndNotPrinted(String url, CapturedOutput output) {
		assertStartFails("--DATABASE_URL=" + url, "--DATABASE_USERNAME=someone", "--DATABASE_PASSWORD=" + SECRET,
				"--DEMO_MODE=false");

		assertThat(output).contains("DATABASE_URL must start with jdbc:postgresql://").doesNotContain(SECRET);
	}

	@ParameterizedTest
	@ValueSource(strings = { "sk_test_", "rk_test_" })
	void demoPasswordsAreOptionalWithoutDemoMode(String testKey) {
		RequiredSettings settings = new RequiredSettings();
		settings.setEnvironment(new MockEnvironment().withProperty("DATABASE_URL", "jdbc:postgresql://localhost/db")
			.withProperty("DATABASE_USERNAME", "someone")
			.withProperty("DATABASE_PASSWORD", SECRET)
			.withProperty("APP_URL", "https://policytrace.example")
			.withProperty("STRIPE_SECRET_KEY", testKey + SECRET)
			.withProperty("STRIPE_WEBHOOK_SECRET", SECRET)
			.withProperty("DOCUSIGN_INTEGRATION_KEY", SECRET)
			.withProperty("DOCUSIGN_USER_ID", SECRET)
			.withProperty("DOCUSIGN_ACCOUNT_ID", SECRET)
			.withProperty("DOCUSIGN_PRIVATE_KEY_BASE64", SECRET));

		assertThatCode(() -> settings.postProcessBeanFactory(null)).doesNotThrowAnyException();
	}

	@Test
	void theSettingsObjectNeverPrintsThePasswords() {
		assertThat(new AppProperties("http://localhost:5173", true, new AppProperties.Demo(true, SECRET, SECRET),
				new AppProperties.Stripe(SECRET, SECRET), new AppProperties.Docusign(SECRET, SECRET, SECRET, SECRET)).toString())
			.doesNotContain(SECRET);
	}

	/** Arguments win over the environment of the machine that runs the tests. */
	private static void assertStartFails(String... args) {
		assertThatThrownBy(() -> SpringApplication.run(PolicyTraceApplication.class, args).close())
			.isInstanceOf(RequiredSettings.InvalidSettingsException.class);
	}

}
