package com.policytrace;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app")
public record AppProperties(boolean cookieSecure, Demo demo) {

	public record Demo(boolean enabled, String brokerPassword, String policyholderPassword) {

		/** Keeps the passwords out of logs. */
		@Override
		public String toString() {
			return "Demo[enabled=" + enabled + "]";
		}
	}

}
