package com.policytrace.fake;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import com.policytrace.AppProperties;
import com.policytrace.BusinessClock;
import com.policytrace.integrationlog.IntegrationLog;
import com.policytrace.signing.SigningGateway;

/** DocuSign in memory. */
public class FakeDocusign implements SigningGateway {

	public record Envelope(String title, String html, Signer signer, State state, String returnUrl) {

		Envelope with(State.Status status) {
			return new Envelope(title, html, signer,
					new State(status, status == State.Status.SIGNED ? new BusinessClock().now() : null), returnUrl);
		}

		Envelope returningTo(String url) {
			return new Envelope(title, html, signer, state, url);
		}
	}

	private final Map<String, Envelope> envelopes = new ConcurrentHashMap<>();

	private final Exchange exchange;

	private final String appUrl;

	FakeDocusign(IntegrationLog log, AppProperties props) {
		this.exchange = new Exchange(IntegrationLog.DOCUSIGN, log);
		this.appUrl = props.url();
	}

	@Override
	public String send(String title, String html, Signer signer) {
		exchange.start("send");
		String id = "envelope-" + UUID.randomUUID();
		envelopes.put(id, new Envelope(title, html, signer, new State(State.Status.WAITING, null), null));
		exchange.answer("send", id, "Document sent");
		return id;
	}

	@Override
	public String signingUrl(String envelopeId, Signer signer, String returnUrl) {
		exchange.start("signingUrl");
		if (envelope(envelopeId).state().status() != State.Status.WAITING) {
			throw exchange.refuse("signingUrl", envelopeId, "This envelope cannot be signed");
		}
		envelopes.computeIfPresent(envelopeId, (id, envelope) -> envelope.returningTo(returnUrl));
		exchange.answer("signingUrl", envelopeId, "Signing link made");
		return appUrl + "/api/fake/docusign/" + envelopeId;
	}

	@Override
	public State check(String envelopeId) {
		exchange.start("check");
		Envelope envelope = envelopes.get(envelopeId);
		State state = envelope == null ? new State(State.Status.CANCELLED, null) : envelope.state();
		exchange.answer("check", envelopeId, "The envelope is " + state.status());
		return state;
	}

	@Override
	public void cancel(String envelopeId, String reason) {
		exchange.start("cancel");
		if (envelope(envelopeId).state().status() != State.Status.WAITING) {
			throw exchange.refuse("cancel", envelopeId, "This envelope cannot be cancelled");
		}
		set(envelopeId, State.Status.CANCELLED);
		exchange.answer("cancel", envelopeId, "Envelope cancelled");
	}

	/** What the customer does on the page. */
	public void set(String envelopeId, State.Status status) {
		envelopes.computeIfPresent(envelopeId, (id, envelope) -> envelope.with(status));
	}

	public Envelope envelope(String envelopeId) {
		Envelope envelope = envelopes.get(envelopeId);
		if (envelope == null) {
			throw exchange.refuse("find", envelopeId, "There is no such envelope");
		}
		return envelope;
	}

	public void setDown(boolean down) {
		exchange.setDown(down);
	}

	public void beforeAnswer(Consumer<String> hook) {
		exchange.beforeAnswer(hook);
	}

	public void reset() {
		exchange.reset();
	}

}
