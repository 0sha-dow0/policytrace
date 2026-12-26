package com.policytrace.fake;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import com.policytrace.AppProperties;
import com.policytrace.integrationlog.IntegrationLog;
import com.policytrace.payment.PaymentGateway;

/** Stripe in memory. Its messages are signed with the webhook secret, like the real ones. */
public class FakeStripe implements PaymentGateway {

	public static final String VISA = "4242";

	/** A message as it arrives at our webhook. */
	public record SignedMessage(String body, String signature) {
	}

	static final class Session {

		final PageRequest request;

		volatile PageState.Status status = PageState.Status.OPEN;

		volatile Receipt receipt;

		private Session(PageRequest request) {
			this.request = request;
		}

	}

	private static final JsonMapper JSON = JsonMapper.shared();

	private final Map<String, Session> sessions = new ConcurrentHashMap<>();

	/** Payments whose page is being opened right now. */
	private final Set<Long> opening = ConcurrentHashMap.newKeySet();

	private final List<String> sentBack = new CopyOnWriteArrayList<>();

	private final Exchange exchange;

	private final String appUrl;

	private final String webhookSecret;

	FakeStripe(IntegrationLog log, AppProperties props) {
		this.exchange = new Exchange(IntegrationLog.STRIPE, log);
		this.appUrl = props.url();
		this.webhookSecret = props.stripe().webhookSecret();
	}

	/** The id contains our payment id, so asking again for the same payment gives the same page. */
	@Override
	public Page open(PageRequest request) {
		exchange.start("open");
		// The real one refuses too, with idempotency_key_in_use.
		if (!opening.add(request.paymentId())) {
			throw exchange.refuse("open", null, "The same request is still running");
		}
		try {
			String sessionId = sessionOf(request.paymentId());
			Session before = sessions.putIfAbsent(sessionId, new Session(request));
			if (before != null && !before.request.equals(request)) {
				throw new IllegalStateException("Stripe refuses to repeat a request with other values");
			}
			exchange.answer("open", sessionId, "Payment page opened");
			return new Page(sessionId, url(sessionId));
		}
		finally {
			opening.remove(request.paymentId());
		}
	}

	@Override
	public PageState check(String sessionId) {
		exchange.start("check");
		PageState state = state(sessionId);
		exchange.answer("check", sessionId, "The page is " + state.status());
		return state;
	}

	@Override
	public PageState close(String sessionId) {
		exchange.start("close");
		Session session = session(sessionId);
		synchronized (session) {
			if (session.status == PageState.Status.OPEN) {
				session.status = PageState.Status.CLOSED;
			}
		}
		PageState state = state(sessionId);
		exchange.answer("close", sessionId, "The page is " + state.status());
		return state;
	}

	@Override
	public void sendBack(String paymentIntentId) {
		exchange.start("sendBack");
		sentBack.add(paymentIntentId);
		exchange.answer("sendBack", paymentIntentId, "Money sent back");
	}

	@Override
	public Message read(String body, String signature) {
		if (!MessageDigest.isEqual(sign(body).getBytes(StandardCharsets.UTF_8),
				signature.getBytes(StandardCharsets.UTF_8))) {
			throw new InvalidSignatureException("Wrong signature");
		}
		JsonNode json = JSON.readTree(body);
		return new Message(json.required("id").stringValue(),
				Message.Type.valueOf(json.required("type").stringValue()), json.path("session").stringValue(null),
				json.has("payment") ? json.get("payment").longValue() : null, json.path("reason").stringValue(null));
	}

	// What the customer does on the page

	public static String sessionOf(long paymentId) {
		return "cs_test_fake_" + paymentId;
	}

	/** Pays with a test card. The fake lets a test do this on a closed page too, which the real one does not. */
	public void customerPays(String sessionId, String last4) {
		Session session = session(sessionId);
		synchronized (session) {
			session.receipt = new Receipt("pi_fake_" + session.request.paymentId(), session.request.amount(), "visa",
					last4, "fingerprint-" + last4);
			session.status = PageState.Status.PAID;
		}
	}

	/** What our app asked Stripe to charge on this page. */
	public PageRequest request(String sessionId) {
		return session(sessionId).request;
	}

	public void pageExpires(String sessionId) {
		session(sessionId).status = PageState.Status.CLOSED;
	}

	/** Makes Stripe report another amount than ours. */
	public void changeAmount(String sessionId, String amount) {
		Session session = session(sessionId);
		Receipt right = session.receipt;
		session.receipt = new Receipt(right.paymentIntentId(), new BigDecimal(amount), right.cardBrand(),
				right.cardLast4(), right.cardFingerprint());
	}

	// Messages

	public SignedMessage paid(String sessionId) {
		return message(Message.Type.PAGE_PAID, sessionId, null, null);
	}

	public SignedMessage closed(String sessionId) {
		return message(Message.Type.PAGE_CLOSED, sessionId, null, null);
	}

	/** Like the real one, this message names our payment and not the page. */
	public SignedMessage declined(long paymentId, String reason) {
		return message(Message.Type.CARD_DECLINED, null, paymentId, reason);
	}

	public SignedMessage message(Message.Type type, String sessionId, Long paymentId, String reason) {
		ObjectNode json = JSON.createObjectNode().put("id", "evt_" + UUID.randomUUID()).put("type", type.name());
		if (sessionId != null) {
			json.put("session", sessionId);
		}
		if (paymentId != null) {
			json.put("payment", paymentId);
		}
		if (reason != null) {
			json.put("reason", reason);
		}
		String body = JSON.writeValueAsString(json);
		return new SignedMessage(body, sign(body));
	}

	// For tests

	public void setDown(boolean down) {
		exchange.setDown(down);
	}

	public void beforeAnswer(Consumer<String> hook) {
		exchange.beforeAnswer(hook);
	}

	public void reset() {
		exchange.reset();
	}

	/** One line for each call, also when a call is repeated for the same money. */
	public List<String> sentBack() {
		return sentBack;
	}

	public PageState state(String sessionId) {
		Session session = session(sessionId);
		synchronized (session) {
			boolean open = session.status == PageState.Status.OPEN;
			return new PageState(session.status, open ? url(sessionId) : null, session.receipt);
		}
	}

	Session session(String sessionId) {
		Session session = sessions.get(sessionId);
		if (session == null) {
			throw exchange.refuse("find", sessionId, "There is no such page");
		}
		return session;
	}

	private String url(String sessionId) {
		return appUrl + "/api/fake/stripe/" + sessionId;
	}

	private String sign(String body) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(webhookSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
			return HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
		}
		catch (GeneralSecurityException e) {
			throw new IllegalStateException(e);
		}
	}

}
