package com.policytrace.fake;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;

import io.swagger.v3.oas.annotations.Hidden;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.policytrace.fake.FakeStripe.SignedMessage;
import com.policytrace.payment.PaymentGateway.PageState;
import com.policytrace.signing.SigningGateway.State;

/**
 * The pages a customer would see at Stripe and DocuSign, as plain HTML. They live in the test folder, which is
 * never part of app.jar. Regular tests do not load them either.
 */
@TestConfiguration(proxyBeanMethods = false)
@Import({ FakePages.StripePage.class, FakePages.DocusignPage.class })
public class FakePages {

	/** Open to everyone, like the real pages. Applies to these paths only. */
	@Bean
	@Order(Ordered.HIGHEST_PRECEDENCE)
	SecurityFilterChain fakePagesSecurity(HttpSecurity http) throws Exception {
		http.securityMatcher("/api/fake/**")
			.csrf(AbstractHttpConfigurer::disable)
			.authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
		return http.build();
	}

	@Hidden
	@RestController
	@RequestMapping("/api/fake/stripe/{sessionId}")
	static class StripePage {

		private final FakeStripe stripe;

		private final Environment environment;

		private final HttpClient http = HttpClient.newHttpClient();

		StripePage(FakeStripe stripe, Environment environment) {
			this.stripe = stripe;
			this.environment = environment;
		}

		@GetMapping(produces = MediaType.TEXT_HTML_VALUE)
		String page(@PathVariable String sessionId) {
			return paymentPage(sessionId, "");
		}

		@PostMapping("/pay")
		ResponseEntity<String> pay(@PathVariable String sessionId) {
			return pay(sessionId, FakeStripe.VISA);
		}

		/** A second card, to choose between when money goes back. */
		@PostMapping("/pay-with-mastercard")
		ResponseEntity<String> payWithMastercard(@PathVariable String sessionId) {
			return pay(sessionId, FakeStripe.MASTERCARD);
		}

		private ResponseEntity<String> pay(String sessionId, String card) {
			if (stripe.state(sessionId).status() == PageState.Status.OPEN) {
				stripe.customerPays(sessionId, card);
				send(stripe.paid(sessionId));
			}
			return redirect(stripe.session(sessionId).request.returnUrl());
		}

		/** Like at Stripe, the customer stays on the page and can try another card. */
		@PostMapping(path = "/decline", produces = MediaType.TEXT_HTML_VALUE)
		String decline(@PathVariable String sessionId) {
			send(stripe.declined(stripe.session(sessionId).request.paymentId(), "Your card was declined."));
			return paymentPage(sessionId, "<p role=\"alert\">Your card was declined. Try another card.</p>");
		}

		@PostMapping("/back")
		ResponseEntity<String> back(@PathVariable String sessionId) {
			return redirect(stripe.session(sessionId).request.returnUrl());
		}

		private String paymentPage(String sessionId, String notice) {
			String path = "/api/fake/stripe/" + sessionId;
			if (stripe.state(sessionId).status() != PageState.Status.OPEN) {
				return html("FAKE STRIPE", "<p>This page is closed.</p>" + button(path + "/back", "Go back"));
			}
			return html("FAKE STRIPE", notice + "<p>$" + stripe.session(sessionId).request.amount() + "</p>"
					+ button(path + "/pay", "Pay") + button(path + "/pay-with-mastercard", "Pay with Mastercard")
					+ button(path + "/decline", "Decline card")
					+ button(path + "/back", "Go back"));
		}

		/** Over real HTTP to our own webhook. */
		private void send(SignedMessage message) {
			URI webhook = URI
				.create("http://localhost:" + environment.getProperty("local.server.port") + "/api/webhooks/stripe");
			HttpRequest request = HttpRequest.newBuilder(webhook)
				.header("Content-Type", "application/json; charset=utf-8")
				.header("Stripe-Signature", message.signature())
				.POST(BodyPublishers.ofString(message.body()))
				.build();
			try {
				int status = http.send(request, BodyHandlers.discarding()).statusCode();
				if (status != 200) {
					throw new IllegalStateException("The webhook answered " + status);
				}
			}
			catch (IOException e) {
				throw new IllegalStateException(e);
			}
			catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new IllegalStateException(e);
			}
		}

	}

	@Hidden
	@RestController
	@RequestMapping("/api/fake/docusign/{envelopeId}")
	static class DocusignPage {

		private final FakeDocusign docusign;

		DocusignPage(FakeDocusign docusign) {
			this.docusign = docusign;
		}

		@GetMapping(produces = MediaType.TEXT_HTML_VALUE)
		String page(@PathVariable String envelopeId) {
			String path = "/api/fake/docusign/" + envelopeId;
			return html("FAKE DOCUSIGN", button(path + "/sign", "Sign") + button(path + "/decline", "Decline")
					+ button(path + "/later", "Finish later"));
		}

		@PostMapping("/sign")
		ResponseEntity<String> sign(@PathVariable String envelopeId) {
			return finish(envelopeId, State.Status.SIGNED);
		}

		@PostMapping("/decline")
		ResponseEntity<String> decline(@PathVariable String envelopeId) {
			return finish(envelopeId, State.Status.DECLINED);
		}

		@PostMapping("/later")
		ResponseEntity<String> later(@PathVariable String envelopeId) {
			return redirect(docusign.envelope(envelopeId).returnUrl());
		}

		private ResponseEntity<String> finish(String envelopeId, State.Status status) {
			if (docusign.envelope(envelopeId).state().status() == State.Status.WAITING) {
				docusign.set(envelopeId, status);
			}
			return redirect(docusign.envelope(envelopeId).returnUrl());
		}

	}

	private static ResponseEntity<String> redirect(String url) {
		return ResponseEntity.status(HttpStatus.SEE_OTHER).location(URI.create(url)).build();
	}

	private static String button(String path, String name) {
		return "<form method=\"post\" action=\"" + path + "\"><button>" + name + "</button></form>";
	}

	private static String html(String name, String content) {
		return """
				<!DOCTYPE html>
				<html lang="en">
				<head><meta charset="utf-8"><title>%1$s</title></head>
				<body style="font-family: sans-serif; margin: 40px">
				<h1 style="font-size: 48px">%1$s</h1>
				<p style="font-size: 24px">Only for tests. Nothing here is real, and no money moves.</p>
				%2$s
				</body>
				</html>
				""".formatted(name, content);
	}

}
