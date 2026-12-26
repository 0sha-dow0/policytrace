package com.policytrace;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** @param url the address people open, without a slash at the end */
@ConfigurationProperties("app")
public record AppProperties(String url, boolean cookieSecure, Demo demo, Stripe stripe, Docusign docusign) {

	public record Demo(boolean enabled, String brokerPassword, String policyholderPassword) {

		/** Keeps the passwords out of logs. */
		@Override
		public String toString() {
			return "Demo[enabled=" + enabled + "]";
		}
	}

	public record Stripe(String secretKey, String webhookSecret) {

		/** Keeps the keys out of logs. */
		@Override
		public String toString() {
			return "Stripe[]";
		}
	}

	public record Docusign(String integrationKey, String userId, String accountId, String privateKeyBase64) {

		/** Keeps the key out of logs. */
		@Override
		public String toString() {
			return "Docusign[]";
		}
	}

}
