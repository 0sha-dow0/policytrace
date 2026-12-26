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

	@Test
	void demoPasswordsAreOptionalWithoutDemoMode() {
		RequiredSettings settings = new RequiredSettings();
		settings.setEnvironment(new MockEnvironment().withProperty("DATABASE_URL", "jdbc:postgresql://localhost/db")
			.withProperty("DATABASE_USERNAME", "someone")
			.withProperty("DATABASE_PASSWORD", SECRET));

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
