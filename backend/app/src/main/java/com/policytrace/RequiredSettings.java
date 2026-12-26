package com.policytrace;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Stops the start with one clear message when a setting is missing or unusable. Runs before the database and
 * the web server start. Names settings but never prints a value, because a value can hold a password.
 */
@Component
class RequiredSettings implements BeanFactoryPostProcessor, EnvironmentAware {

	private Environment environment;

	@Override
	public void setEnvironment(Environment environment) {
		this.environment = environment;
	}

	@Override
	public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) {
		List<String> problems = new ArrayList<>();
		require("DATABASE_URL", "is missing.", problems);
		require("DATABASE_USERNAME", "is missing.", problems);
		require("DATABASE_PASSWORD", "is missing.", problems);
		if (environment.getProperty("app.demo.enabled", Boolean.class, false)) {
			require("DEMO_BROKER_PASSWORD", "is missing. It is required when DEMO_MODE is true.", problems);
			require("DEMO_POLICYHOLDER_PASSWORD", "is missing. It is required when DEMO_MODE is true.", problems);
		}

		// Libraries log the address, or repeat it in their errors, including a password inside it.
		String url = environment.getProperty("DATABASE_URL", "");
		if (StringUtils.hasText(url) && (!url.startsWith("jdbc:postgresql://") || holdsPassword(url))) {
			problems.add("DATABASE_URL must start with jdbc:postgresql:// and must not contain the user name or password.");
		}

		if (!problems.isEmpty()) {
			throw new InvalidSettingsException(problems);
		}
	}

	/** Either user:password@host, or a parameter such as password= or sslpassword=. */
	private static boolean holdsPassword(String url) {
		return url.contains("@") || url.toLowerCase(Locale.ROOT).contains("password=");
	}

	private void require(String name, String problem, List<String> problems) {
		if (!StringUtils.hasText(environment.getProperty(name))) {
			problems.add(name + " " + problem);
		}
	}

	static class InvalidSettingsException extends RuntimeException {

		InvalidSettingsException(List<String> problems) {
			super(String.join(System.lineSeparator(), problems));
		}

	}

	/** Prints the problems as Spring Boot's short startup report instead of a stack trace. */
	static class Analyzer extends AbstractFailureAnalyzer<InvalidSettingsException> {

		@Override
		protected FailureAnalysis analyze(Throwable rootFailure, InvalidSettingsException cause) {
			return new FailureAnalysis(cause.getMessage(),
					"Set these environment variables and start again. .env.example lists them all.", cause);
		}

	}

}
