package com.policytrace.integrationlog;

/**
 * The record of every exchange with Stripe and DocuSign. Summaries are plain sentences without secrets, and
 * without card data beyond brand and last 4.
 */
public interface IntegrationLog {

	String STRIPE = "service:stripe";

	String DOCUSIGN = "service:docusign";

	/** What we asked a service and how it went. Saved on its own, so it stays even if the rest is rolled back. */
	void sent(String service, String action, String externalId, boolean ok, String summary);

	/**
	 * A message a service sent us, saved together with what it changes.
	 *
	 * @return false when this message arrived before, so it must be ignored
	 */
	boolean received(String service, String action, String messageId, String summary);

}
