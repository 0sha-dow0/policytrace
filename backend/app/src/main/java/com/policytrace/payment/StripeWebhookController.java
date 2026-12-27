package com.policytrace.payment;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import com.policytrace.integrationlog.ServiceUnavailableException;
import com.policytrace.payment.PaymentGateway.InvalidSignatureException;
import com.policytrace.refund.RefundService;
import com.policytrace.web.ApiException;

/** Messages from Stripe. Open to anyone, so nothing is believed before its signature is checked. */
@Tag(name = "Payments")
@RestController
class StripeWebhookController {

	/** Far more than Stripe sends. Without a limit, anyone could fill the server's small memory. */
	private static final int MAX_BYTES = 1_000_000;

	private final PaymentGateway gateway;

	private final PaymentService payments;

	private final RefundService refunds;

	StripeWebhookController(PaymentGateway gateway, PaymentService payments, RefundService refunds) {
		this.gateway = gateway;
		this.payments = payments;
		this.refunds = refunds;
	}

	/** The signature covers the exact text, so the body is read as it is and not as JSON. */
	@Operation(summary = "For messages from Stripe only. Each needs a valid signature")
	@PostMapping("/api/webhooks/stripe")
	void receive(InputStream body, @RequestHeader(name = "Stripe-Signature", required = false) String signature)
			throws IOException {
		byte[] bytes = body.readNBytes(MAX_BYTES + 1);
		if (signature == null || bytes.length > MAX_BYTES) {
			throw refused();
		}
		PaymentGateway.Message message;
		try {
			message = gateway.read(new String(bytes, StandardCharsets.UTF_8), signature);
		}
		catch (InvalidSignatureException e) {
			throw refused();
		}
		try {
			if (message.type() == PaymentGateway.Message.Type.REFUND_CHANGED) {
				refunds.receive(message);
			}
			else {
				payments.receive(message);
			}
		}
		catch (ServiceUnavailableException e) {
			// A 500 makes Stripe send the message again later.
			throw new IllegalStateException("Stripe did not answer while its own message was handled", e);
		}
	}

	private static ApiException refused() {
		return new ApiException(HttpStatus.BAD_REQUEST, "BAD_REQUEST", "This is not a message signed by Stripe.");
	}

}
