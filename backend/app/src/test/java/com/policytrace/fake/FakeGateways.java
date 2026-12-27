package com.policytrace.fake;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import com.policytrace.AppProperties;
import com.policytrace.integrationlog.IntegrationLog;

/** Replaces Stripe and DocuSign in all tests, so no test ever calls them. */
@TestConfiguration(proxyBeanMethods = false)
public class FakeGateways {

	@Bean
	@Primary
	FakeStripe fakeStripe(IntegrationLog log, AppProperties props) {
		return new FakeStripe(log, props);
	}

	@Bean
	@Primary
	FakeDocusign fakeDocusign(IntegrationLog log, AppProperties props) {
		return new FakeDocusign(log, props);
	}

}
