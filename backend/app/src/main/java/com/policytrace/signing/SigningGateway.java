package com.policytrace.signing;

import java.time.Instant;

/**
 * Everything the app asks of DocuSign. No DocuSign detail appears outside the implementation. Tests use a fake.
 *
 * <p>Each call may throw a ServiceUnavailableException.
 */
public interface SigningGateway {

	/** The place in the document where the signature goes. The text is there but not visible. */
	String SIGN_HERE = "/sign-here/";

	/** Sends one page of HTML for signing and returns DocuSign's envelope id. */
	String send(String title, String html, Signer signer);

	/** A link that works once, for a few minutes. The signer comes back to the return address. */
	String signingUrl(String envelopeId, Signer signer, String returnUrl);

	/** Asks DocuSign for the real state. */
	State check(String envelopeId);

	/** Tells DocuSign the document is no longer needed. */
	void cancel(String envelopeId, String reason);

	record Signer(String name, String email) {
	}

	/** The time is only there when SIGNED. */
	record State(Status status, Instant signedAt) {

		public enum Status {

			WAITING, SIGNED, DECLINED, CANCELLED

		}

	}

}
