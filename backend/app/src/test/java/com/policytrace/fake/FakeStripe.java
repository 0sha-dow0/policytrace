package com.policytrace.fake;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;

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

	public static final String MASTERCARD = "4444";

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

	/** One refund. Its status can change later, like at the real one. */
	private static final class MadeRefund {

		final String id = "re_fake_" + UUID.randomUUID();

		final RefundRequest request;

		final Instant createdAt = Instant.now();

		volatile RefundState.Status status;

		private MadeRefund(RefundRequest request, RefundState.Status status) {
			this.request = request;
			this.status = status;
		}

	}

	private static final JsonMapper JSON = JsonMapper.shared();

	private final Map<String, Session> sessions = new ConcurrentHashMap<>();

	/** Payments whose page is being opened right now. */
	private final Set<Long> opening = ConcurrentHashMap.newKeySet();

	private final List<String> sentBack = new CopyOnWriteArrayList<>();

	/** Payments without a page, by their id. */
	private final Map<String, Receipt> demoPayments = new ConcurrentHashMap<>();

	/** In the order they were made. Guarded by itself. */
	private final List<MadeRefund> refunds = new ArrayList<>();

	/** Ids that Stripe does not know any more, until the reset. */
	private final Set<String> forgotten = ConcurrentHashMap.newKeySet();

	private volatile BigDecimal tooMuch = BigDecimal.ZERO;

	private volatile Function<RefundRequest, RefundState.Status> refundResult = request -> RefundState.Status.SUCCEEDED;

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
		synchronized (refunds) {
			BigDecimal left = received(paymentIntentId).subtract(onItsWay(paymentIntentId));
			if (left.signum() > 0) {
				refunds.add(withoutNotes(paymentIntentId, left, RefundState.Status.SUCCEEDED));
			}
		}
		exchange.answer("sendBack", paymentIntentId, "Money sent back");
	}

	/** The same attempt gives the same refund. Like the real one, it never sends back more than was paid. */
	@Override
	public RefundState refund(RefundRequest request) {
		exchange.start("refund");
		MadeRefund refund;
		synchronized (refunds) {
			refund = refunds.stream()
				.filter(made -> made.request.partId() == request.partId()
						&& made.request.attempt().equals(request.attempt()))
				.findFirst()
				.orElse(null);
			if (refund == null) {
				if (onItsWay(request.paymentIntentId()).add(request.amount()).compareTo(received(request.paymentIntentId())) > 0) {
					throw new AssertionError("More would go back than was paid with " + request.paymentIntentId());
				}
				refund = new MadeRefund(request, refundResult.apply(request));
				refunds.add(refund);
			}
			else if (!refund.request.equals(request)) {
				throw new IllegalStateException("Stripe refuses to repeat a request with other values");
			}
		}
		RefundState state = state(refund);
		exchange.answer("refund", refund.id, "The refund is " + state.status());
		return state;
	}

	@Override
	public Receipt payDemo(BigDecimal amount, TestCard card, String description) {
		exchange.start("payDemo");
		String last4 = card == TestCard.VISA ? VISA : MASTERCARD;
		Receipt receipt = receipt("pi_fake_demo_" + UUID.randomUUID(), amount.add(tooMuch), last4);
		demoPayments.put(receipt.paymentIntentId(), receipt);
		exchange.answer("payDemo", receipt.paymentIntentId(), "Paid " + amount);
		return receipt;
	}

	@Override
	public RefundState refundDemo(String paymentIntentId, BigDecimal amount) {
		MadeRefund refund = withoutNotes(paymentIntentId, amount, refundResult.apply(null));
		exchange.start("refundDemo");
		synchronized (refunds) {
			refunds.add(refund);
		}
		exchange.answer("refundDemo", refund.id, "The refund is " + refund.status);
		return state(refund);
	}

	@Override
	public RefundState checkRefund(String refundId) {
		exchange.start("checkRefund");
		RefundState state = state(refund(refundId));
		exchange.answer("checkRefund", refundId, "The refund is " + state.status());
		return state;
	}

	/** Like the real one, it writes no line to the log. */
	@Override
	public Map<String, Facts> lookUp(Collection<String> paymentIntentIds, Collection<String> sessionIds) {
		exchange.start("lookUp");
		Map<String, Facts> facts = new HashMap<>();
		paymentIntentIds.stream()
			.filter(id -> !forgotten.contains(id))
			.forEach(id -> receipts().filter(receipt -> receipt.paymentIntentId().equals(id))
				.forEach(receipt -> facts.put(id, facts(PageState.Status.PAID, receipt))));
		sessionIds.stream().filter(id -> !forgotten.contains(id) && sessions.containsKey(id)).forEach(id -> {
			PageState page = state(id);
			facts.put(id, facts(page.status(), page.receipt()));
		});
		exchange.answerWithoutLog("lookUp");
		return facts;
	}

	private Facts facts(PageState.Status status, Receipt receipt) {
		if (status != PageState.Status.PAID) {
			return new Facts(status, new BigDecimal("0.00"), "usd", List.of());
		}
		synchronized (refunds) {
			return new Facts(status, receipt.amount(), "usd",
					refunds.stream()
						.filter(made -> made.request.paymentIntentId().equals(receipt.paymentIntentId())
								&& !forgotten.contains(made.id))
						.map(FakeStripe::facts)
						.toList());
		}
	}

	private static RefundFacts facts(MadeRefund made) {
		boolean ofPart = made.request.partId() != 0;
		return new RefundFacts(made.id, made.request.amount(), made.status, made.createdAt,
				ofPart ? made.request.partId() : null, ofPart ? made.request.attempt() : null);
	}

	@Override
	public Message read(String body, String signature) {
		if (!MessageDigest.isEqual(sign(body).getBytes(StandardCharsets.UTF_8),
				signature.getBytes(StandardCharsets.UTF_8))) {
			throw new InvalidSignatureException("Wrong signature");
		}
		JsonNode json = JSON.readTree(body);
		if (json.has("refund")) {
			return new Message(json.required("id").stringValue(),
					new Message.RefundRef(json.get("refund").stringValue(), json.required("part").longValue(),
							Instant.parse(json.required("attempt").stringValue())));
		}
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
			session.receipt = receipt("pi_fake_" + session.request.paymentId(), session.request.amount(), last4);
			session.status = PageState.Status.PAID;
		}
	}

	private static Receipt receipt(String paymentIntentId, BigDecimal amount, String last4) {
		return new Receipt(paymentIntentId, amount, last4.equals(MASTERCARD) ? "mastercard" : "visa", last4,
				"fingerprint-" + last4);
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

	/** Someone refunds a payment on Stripe's own website. */
	public String refundedByHand(String paymentIntentId, String amount) {
		MadeRefund refund = withoutNotes(paymentIntentId, new BigDecimal(amount), RefundState.Status.SUCCEEDED);
		synchronized (refunds) {
			refunds.add(refund);
		}
		return refund.id;
	}

	private static MadeRefund withoutNotes(String paymentIntentId, BigDecimal amount, RefundState.Status status) {
		return new MadeRefund(new RefundRequest(0, Instant.EPOCH, paymentIntentId, amount), status);
	}

	/** Makes Stripe say that it does not know a page, a payment or a refund, until the reset. */
	public void forget(String id) {
		forgotten.add(id);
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

	/** What the real one sends as refund.updated or refund.failed. It says which refund, not how it went. */
	public SignedMessage refundChanged(String refundId) {
		RefundRequest request = refund(refundId).request;
		String body = JSON.writeValueAsString(JSON.createObjectNode()
			.put("id", "evt_" + UUID.randomUUID())
			.put("refund", refundId)
			.put("part", request.partId())
			.put("attempt", request.attempt().toString()));
		return new SignedMessage(body, sign(body));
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
		refundResult = request -> RefundState.Status.SUCCEEDED;
		tooMuch = BigDecimal.ZERO;
		forgotten.clear();
	}

	/** Makes Stripe take more for demo data than we asked for, until the reset. */
	public void takeTooMuch(String amount) {
		tooMuch = new BigDecimal(amount);
	}

	/** How new refunds go, until the reset. */
	public void refundsGo(Function<RefundRequest, RefundState.Status> result) {
		refundResult = result;
	}

	/** Changes a refund at Stripe. We only hear of it by a message or by asking. */
	public void refundGoes(String refundId, RefundState.Status status) {
		refund(refundId).status = status;
	}

	/** The refunds made for one of our payments, oldest first, also failed ones. */
	public List<String> refundsOf(long paymentId) {
		synchronized (refunds) {
			return refunds.stream()
				.filter(made -> made.request.paymentIntentId().equals("pi_fake_" + paymentId))
				.map(made -> made.id)
				.toList();
		}
	}

	/** The money that really went back to one of our payments. */
	public BigDecimal refunded(long paymentId) {
		return refunded("pi_fake_" + paymentId);
	}

	public BigDecimal refunded(String paymentIntentId) {
		synchronized (refunds) {
			return sum(paymentIntentId, Set.of(RefundState.Status.SUCCEEDED));
		}
	}

	/** Every payment for demo data so far. */
	public Map<String, Receipt> demoPayments() {
		return demoPayments;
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
		if (session == null || forgotten.contains(sessionId)) {
			throw unknown("find", sessionId, "There is no such page");
		}
		return session;
	}

	private UnknownIdException unknown(String action, String id, String problem) {
		return new UnknownIdException(IntegrationLog.STRIPE, problem, exchange.refuse(action, id, problem));
	}

	private Stream<Receipt> receipts() {
		return Stream.concat(demoPayments.values().stream(),
				sessions.values().stream().map(session -> session.receipt).filter(Objects::nonNull));
	}

	private BigDecimal received(String paymentIntentId) {
		if (demoPayments.containsKey(paymentIntentId)) {
			return demoPayments.get(paymentIntentId).amount();
		}
		return session(sessionOf(Long.parseLong(paymentIntentId.substring("pi_fake_".length())))).receipt.amount();
	}

	private BigDecimal onItsWay(String paymentIntentId) {
		return sum(paymentIntentId, Set.of(RefundState.Status.SUCCEEDED, RefundState.Status.PROCESSING));
	}

	private BigDecimal sum(String paymentIntentId, Set<RefundState.Status> statuses) {
		return refunds.stream()
			.filter(made -> made.request.paymentIntentId().equals(paymentIntentId) && statuses.contains(made.status))
			.map(made -> made.request.amount())
			.reduce(BigDecimal.ZERO, BigDecimal::add);
	}

	private MadeRefund refund(String refundId) {
		synchronized (refunds) {
			return refunds.stream()
				.filter(made -> made.id.equals(refundId) && !forgotten.contains(refundId))
				.findFirst()
				.orElseThrow(() -> unknown("checkRefund", refundId, "There is no such refund"));
		}
	}

	private static RefundState state(MadeRefund refund) {
		RefundState.Status status = refund.status;
		return new RefundState(refund.id, status,
				status == RefundState.Status.FAILED ? "The card has expired or was canceled." : null);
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
