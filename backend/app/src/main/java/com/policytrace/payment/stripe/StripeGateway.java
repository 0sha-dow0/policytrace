package com.policytrace.payment.stripe;

import static com.policytrace.integrationlog.IntegrationLog.STRIPE;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;

import com.stripe.Stripe;
import com.stripe.StripeClient;
import com.stripe.exception.ApiConnectionException;
import com.stripe.exception.InvalidRequestException;
import com.stripe.exception.SignatureVerificationException;
import com.stripe.exception.StripeException;
import com.stripe.model.Charge;
import com.stripe.model.Event;
import com.stripe.model.PaymentIntent;
import com.stripe.model.Refund;
import com.stripe.model.StripeCollection;
import com.stripe.model.checkout.Session;
import com.stripe.net.RequestOptions;
import com.stripe.param.PaymentIntentCreateParams;
import com.stripe.param.PaymentIntentRetrieveParams;
import com.stripe.param.RefundCreateParams;
import com.stripe.param.RefundListParams;
import com.stripe.param.checkout.SessionCreateParams;
import com.stripe.param.checkout.SessionCreateParams.AdaptivePricing;
import com.stripe.param.checkout.SessionCreateParams.AllowedPaymentMethodType;
import com.stripe.param.checkout.SessionCreateParams.AutomaticTax;
import com.stripe.param.checkout.SessionCreateParams.LineItem;
import com.stripe.param.checkout.SessionCreateParams.PaymentIntentData;
import com.stripe.param.checkout.SessionCreateParams.WalletOptions;
import com.stripe.param.checkout.SessionRetrieveParams;
import com.stripe.service.checkout.SessionService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.policytrace.AppProperties;
import com.policytrace.integrationlog.IntegrationLog;
import com.policytrace.integrationlog.ServiceUnavailableException;
import com.policytrace.payment.PaymentGateway;

/** Takes payments on Stripe's hosted page and sends money back. No other class knows Stripe. */
@Component
class StripeGateway implements PaymentGateway {

	/** Stripe gives our own notes back with each page and in each message. */
	private static final String PAYMENT_ID = "payment_id";

	private static final String APP_URL = "app_url";

	private static final String REFUND_PART_ID = "refund_part_id";

	private static final String REFUND_ATTEMPT = "refund_attempt";

	/** Marks what was made for demo data. It has no app address, so {@link #read} takes no message about it. */
	private static final String DEMO = "demo";

	private static final String DOLLARS = "usd";

	/** How long the second of two clicks waits for the page of the first one. */
	private static final Duration PATIENCE = Duration.ofSeconds(8);

	/** Stripe forgets idempotency keys after a day. A little less, to be safe. */
	private static final Duration KEYS_LAST = Duration.ofHours(23);

	private static final String OPEN_PAGE = "Open payment page";

	private static final String CHECK_PAGE = "Check payment page";

	private static final String CLOSE_PAGE = "Close payment page";

	private static final String SEND_BACK = "Send payment back";

	private static final String REFUND = "Refund part of a payment";

	private static final String CHECK_REFUND = "Check refund";

	private static final String COMPARE = "Compare with Stripe";

	private static final String DEMO_PAYMENT = "Demo payment";

	private static final String DEMO_REFUND = "Demo refund";

	/** The server is small, and Stripe limits the pace. */
	private static final int AT_THE_SAME_TIME = 4;

	private final StripeClient stripe;

	private final String webhookSecret;

	private final String appUrl;

	private final IntegrationLog log;

	/** One for all comparisons, so two people who compare at the same moment do not ask twice as fast. */
	private final Semaphore turns = new Semaphore(AT_THE_SAME_TIME);

	/** Stripe has one address for the sandbox and for real money. The key decides which one it is. */
	@Autowired
	StripeGateway(AppProperties app, IntegrationLog log) {
		this(app, log, Stripe.LIVE_API_BASE, 5000);
	}

	StripeGateway(AppProperties app, IntegrationLog log, String address, int readTimeoutMs) {
		// The server has few threads, so none of them waits long. The library repeats a request with the same
		// idempotency key, so a repeat never does anything twice.
		this.stripe = StripeClient.builder()
			.setApiKey(app.stripe().secretKey())
			.setApiBase(address)
			.setConnectTimeout(3000)
			.setReadTimeout(readTimeoutMs)
			.setMaxNetworkRetries(1)
			.build();
		this.webhookSecret = app.stripe().webhookSecret();
		this.appUrl = app.url();
		this.log = log;
	}

	@Override
	public Page open(PageRequest request) {
		// Fails instead of rounding when there are more than 2 decimals.
		long cents = request.amount().movePointRight(2).longValueExact();
		Map<String, String> notes = Map.of(PAYMENT_ID, String.valueOf(request.paymentId()), APP_URL, appUrl);

		SessionCreateParams page = SessionCreateParams.builder()
			.setMode(SessionCreateParams.Mode.PAYMENT)
			.addAllowedPaymentMethodType(AllowedPaymentMethodType.CARD)
			.setWalletOptions(WalletOptions.builder()
				.setLink(WalletOptions.Link.builder().setDisplay(WalletOptions.Link.Display.NEVER).build())
				.build())
			// Otherwise Stripe may offer to pay in the customer's own currency.
			.setAdaptivePricing(AdaptivePricing.builder().setEnabled(false).build())
			.setCustomerEmail(request.customerEmail())
			// Nothing on the page may change the total.
			.setAllowPromotionCodes(false)
			.setAutomaticTax(AutomaticTax.builder().setEnabled(false).build())
			.addLineItem(LineItem.builder()
				.setQuantity(1L)
				.setAdjustableQuantity(LineItem.AdjustableQuantity.builder().setEnabled(false).build())
				.setPriceData(LineItem.PriceData.builder()
					.setCurrency(DOLLARS)
					.setUnitAmount(cents)
					.setProductData(
							LineItem.PriceData.ProductData.builder().setName(request.description()).build())
					.build())
				.build())
			.putAllMetadata(notes)
			// A message about a declined card names only the payment intent, so it needs the notes too.
			.setPaymentIntentData(
					PaymentIntentData.builder().setDescription(request.description()).putAllMetadata(notes).build())
			.setSuccessUrl(request.returnUrl())
			.setCancelUrl(request.returnUrl())
			.build();
		RequestOptions samePage = RequestOptions.builder().setIdempotencyKey(pageKey(request)).build();

		Session session = ask(OPEN_PAGE, null, () -> create(page, samePage));
		if (!Long.valueOf(cents).equals(session.getAmountTotal()) || !DOLLARS.equals(session.getCurrency())) {
			ServiceUnavailableException wrongAmount = failed(OPEN_PAGE, session.getId(),
					"The page asks for %s cents in %s instead of %s, so we close it.".formatted(
							session.getAmountTotal(), session.getCurrency(), text(request.amount())),
					null);
			close(session.getId());
			throw wrongAmount;
		}
		log.sent(STRIPE, OPEN_PAGE, session.getId(), true,
				"Opened a page for payment %d, %s.".formatted(request.paymentId(), text(request.amount())));
		return new Page(session.getId(), session.getUrl());
	}

	/**
	 * While Stripe still works on the first of two clicks, it refuses the second one, which has the same key. So
	 * the second one asks again until it gets the same page.
	 */
	private Session create(SessionCreateParams page, RequestOptions samePage) throws StripeException {
		Instant giveUp = Instant.now().plus(PATIENCE);
		while (true) {
			try {
				return sessions().create(page, samePage);
			}
			catch (StripeException e) {
				// No pause here: the library already waited half a second before it gave up.
				if (!"idempotency_key_in_use".equals(e.getCode()) || Instant.now().isAfter(giveUp)) {
					throw e;
				}
			}
		}
	}

	@Override
	public PageState check(String sessionId) {
		// Brings the payment and its card along, so one call is enough.
		SessionRetrieveParams withCard = SessionRetrieveParams.builder()
			.addExpand("payment_intent.latest_charge")
			.build();
		Session session = ask(CHECK_PAGE, sessionId, () -> sessions().retrieve(sessionId, withCard));

		String status = session.getStatus() + ", " + session.getPaymentStatus();
		return switch (status) {
			case "complete, paid" -> {
				PaymentIntent paid = session.getPaymentIntentObject();
				if (!DOLLARS.equals(paid.getCurrency())) {
					throw failed(CHECK_PAGE, sessionId,
							"The payment is in " + paid.getCurrency() + " and not in US dollars.", null);
				}
				Receipt receipt = receipt(paid);
				log.sent(STRIPE, CHECK_PAGE, sessionId, true, "Paid %s with %s ending in %s."
					.formatted(text(receipt.amount()), receipt.cardBrand(), receipt.cardLast4()));
				yield new PageState(PageState.Status.PAID, null, receipt);
			}
			case "open, unpaid" -> {
				log.sent(STRIPE, CHECK_PAGE, sessionId, true, "The page is open and not paid.");
				yield new PageState(PageState.Status.OPEN, session.getUrl(), null);
			}
			case "expired, unpaid" -> {
				log.sent(STRIPE, CHECK_PAGE, sessionId, true, "The page is closed and was not paid.");
				yield new PageState(PageState.Status.CLOSED, null, null);
			}
			default -> throw failed(CHECK_PAGE, sessionId, "Stripe gave an unexpected state: " + status + ".", null);
		};
	}

	@Override
	public PageState close(String sessionId) {
		try {
			sessions().expire(sessionId);
		}
		catch (InvalidRequestException e) {
			log.sent(STRIPE, CLOSE_PAGE, sessionId, false, "Stripe refused, so we ask for the real state.");
			PageState state = check(sessionId);
			if (state.status() == PageState.Status.OPEN) {
				throw failed(CLOSE_PAGE, sessionId, e);
			}
			return state;
		}
		catch (StripeException e) {
			throw failed(CLOSE_PAGE, sessionId, e);
		}
		log.sent(STRIPE, CLOSE_PAGE, sessionId, true, "Closed the page. It was not paid.");
		return new PageState(PageState.Status.CLOSED, null, null);
	}

	@Override
	public void sendBack(String paymentIntentId) {
		RefundCreateParams everything = RefundCreateParams.builder().setPaymentIntent(paymentIntentId).build();
		RequestOptions once = RequestOptions.builder().setIdempotencyKey("send back " + paymentIntentId).build();
		Refund refund;
		try {
			refund = stripe.v1().refunds().create(everything, once);
		}
		catch (StripeException e) {
			// Stripe forgets idempotency keys after a day, but never sends more back than was paid.
			if ("charge_already_refunded".equals(e.getCode())) {
				log.sent(STRIPE, SEND_BACK, paymentIntentId, true, "It was already sent back.");
				return;
			}
			throw failed(SEND_BACK, paymentIntentId, e);
		}
		if (!"succeeded".equals(refund.getStatus()) && !"pending".equals(refund.getStatus())) {
			throw failed(SEND_BACK, paymentIntentId, "The refund is " + refund.getStatus() + ".", null);
		}
		log.sent(STRIPE, SEND_BACK, paymentIntentId, true, "Sent %s back, refund %s."
			.formatted(text(dollars(refund.getAmount())), refund.getId()));
	}

	@Override
	public RefundState refund(RefundRequest request) {
		RefundCreateParams part = RefundCreateParams.builder()
			.setPaymentIntent(request.paymentIntentId())
			.setAmount(request.amount().movePointRight(2).longValueExact())
			.putMetadata(REFUND_PART_ID, String.valueOf(request.partId()))
			.putMetadata(REFUND_ATTEMPT, request.attempt().toString())
			.putMetadata(APP_URL, appUrl)
			.build();
		RequestOptions once = RequestOptions.builder()
			.setIdempotencyKey(
					"refund part %d %s %s".formatted(request.partId(), request.attempt(), request.paymentIntentId()))
			.build();
		if (request.attempt().isBefore(Instant.now().minus(KEYS_LAST))) {
			Optional<Refund> earlier = find(request);
			if (earlier.isPresent()) {
				return state(REFUND, earlier.get());
			}
		}
		try {
			return state(REFUND, stripe.v1().refunds().create(part, once));
		}
		catch (InvalidRequestException e) {
			// Stripe understood the request and will not do it. There is no refund, so this attempt is over.
			log.sent(STRIPE, REFUND, request.paymentIntentId(), false,
					"Stripe refused to refund %s: %s.".formatted(text(request.amount()), e.getCode()));
			return new RefundState(null, RefundState.Status.FAILED, "Stripe did not accept this refund.");
		}
		catch (StripeException e) {
			throw failed(REFUND, request.paymentIntentId(), e);
		}
	}

	/** After a day the key alone no longer stops a second refund. Then our notes tell whether there is one. */
	private Optional<Refund> find(RefundRequest request) {
		RefundListParams ofPayment = RefundListParams.builder()
			.setPaymentIntent(request.paymentIntentId())
			.setLimit(100L)
			.build();
		return ask(REFUND, request.paymentIntentId(), () -> stripe.v1().refunds().list(ofPayment)).getData()
			.stream()
			.filter(refund -> refund.getMetadata() != null
					&& String.valueOf(request.partId()).equals(refund.getMetadata().get(REFUND_PART_ID))
					&& request.attempt().toString().equals(refund.getMetadata().get(REFUND_ATTEMPT)))
			.findFirst();
	}

	@Override
	public RefundState checkRefund(String refundId) {
		return state(CHECK_REFUND, ask(CHECK_REFUND, refundId, () -> stripe.v1().refunds().retrieve(refundId)));
	}

	@Override
	public Map<String, Facts> lookUp(Collection<String> paymentIntentIds, Collection<String> sessionIds) {
		Map<String, Question<Found>> questions = new LinkedHashMap<>();
		paymentIntentIds.forEach(id -> questions.put(id, () -> findPayment(id)));
		sessionIds.forEach(id -> questions.put(id, () -> findPage(id)));
		Map<String, Facts> facts = new HashMap<>();
		askAll(questions).forEach((id, found) -> facts.put(id, facts(found)));
		return facts;
	}

	/** @param payment null while nobody has tried to pay on the page */
	private record Found(PageState.Status status, String currency, PaymentIntent payment, List<Refund> refunds) {
	}

	private Found findPayment(String paymentIntentId) throws StripeException {
		// Brings the refunds along, so one call is enough.
		PaymentIntent payment = stripe.v1().paymentIntents().retrieve(paymentIntentId,
				PaymentIntentRetrieveParams.builder().addExpand("latest_charge.refunds").build());
		PageState.Status status = switch (payment.getStatus()) {
			case "succeeded" -> PageState.Status.PAID;
			case "canceled" -> PageState.Status.CLOSED;
			default -> PageState.Status.OPEN;
		};
		return new Found(status, payment.getCurrency(), payment, refundsOf(payment));
	}

	private Found findPage(String sessionId) throws StripeException {
		Session session = sessions().retrieve(sessionId,
				SessionRetrieveParams.builder().addExpand("payment_intent.latest_charge.refunds").build());
		PageState.Status status = "paid".equals(session.getPaymentStatus()) ? PageState.Status.PAID
				: "expired".equals(session.getStatus()) ? PageState.Status.CLOSED : PageState.Status.OPEN;
		PaymentIntent payment = session.getPaymentIntentObject();
		return new Found(status, session.getCurrency(), payment, payment == null ? List.of() : refundsOf(payment));
	}

	/** A payment brings only its 10 newest refunds along. When there are more, Stripe is asked for the older ones. */
	private List<Refund> refundsOf(PaymentIntent payment) throws StripeException {
		if (payment.getLatestChargeObject() == null) {
			return List.of();
		}
		StripeCollection<Refund> page = payment.getLatestChargeObject().getRefunds();
		List<Refund> refunds = new ArrayList<>(page.getData());
		while (page.getHasMore()) {
			page = stripe.v1()
				.refunds()
				.list(RefundListParams.builder()
					.setPaymentIntent(payment.getId())
					.setLimit(100L)
					.setStartingAfter(refunds.getLast().getId())
					.build());
			refunds.addAll(page.getData());
		}
		return refunds;
	}

	/** The answers by id, without the ids that Stripe does not know. Stops at the first question that fails. */
	private <T> Map<String, T> askAll(Map<String, Question<T>> questions) {
		Map<String, T> answers = new HashMap<>();
		Map<String, Future<Optional<T>>> asked = new LinkedHashMap<>();
		// Closing waits for the questions that are still running.
		try (ExecutorService threads = Executors.newFixedThreadPool(AT_THE_SAME_TIME)) {
			questions.forEach((id, question) -> asked.put(id, threads.submit(() -> askInTurn(question))));
			for (Map.Entry<String, Future<Optional<T>>> each : asked.entrySet()) {
				try {
					each.getValue().get().ifPresent(answer -> answers.put(each.getKey(), answer));
				}
				catch (ExecutionException e) {
					asked.values().forEach(other -> other.cancel(true));
					if (e.getCause() instanceof StripeException problem) {
						throw failed(COMPARE, each.getKey(), problem);
					}
					throw new IllegalStateException(e.getCause());
				}
				catch (InterruptedException e) {
					asked.values().forEach(other -> other.cancel(true));
					Thread.currentThread().interrupt();
					throw new IllegalStateException("Stopped while waiting for Stripe", e);
				}
			}
		}
		return answers;
	}

	private <T> Optional<T> askInTurn(Question<T> question) throws StripeException, InterruptedException {
		turns.acquire();
		try {
			return Optional.of(question.ask());
		}
		catch (InvalidRequestException e) {
			if (isUnknownId(e)) {
				return Optional.empty();
			}
			throw e;
		}
		finally {
			turns.release();
		}
	}

	private Facts facts(Found found) {
		boolean paid = found.status() == PageState.Status.PAID;
		return new Facts(found.status(), dollars(paid ? found.payment().getAmountReceived() : 0), found.currency(),
				found.refunds().stream().map(this::facts).toList());
	}

	private RefundFacts facts(Refund refund) {
		Map<String, String> notes = refund.getMetadata() == null ? Map.of() : refund.getMetadata();
		boolean ofPart = notes.containsKey(REFUND_PART_ID) && notes.containsKey(REFUND_ATTEMPT);
		return new RefundFacts(refund.getId(), dollars(refund.getAmount()), status(COMPARE, refund),
				Instant.ofEpochSecond(refund.getCreated()), ofPart ? Long.valueOf(notes.get(REFUND_PART_ID)) : null,
				ofPart ? Instant.parse(notes.get(REFUND_ATTEMPT)) : null);
	}

	@Override
	public Receipt payDemo(BigDecimal amount, TestCard card, String description) {
		PaymentIntentCreateParams payment = PaymentIntentCreateParams.builder()
			.setAmount(amount.movePointRight(2).longValueExact())
			.setCurrency(DOLLARS)
			.setPaymentMethod(card == TestCard.VISA ? "pm_card_visa" : "pm_card_mastercard")
			.addAllowedPaymentMethodType(PaymentIntentCreateParams.AllowedPaymentMethodType.CARD)
			.setConfirm(true)
			.setDescription(description)
			.putMetadata(DEMO, "true")
			.addExpand("latest_charge")
			.build();
		PaymentIntent paid = ask(DEMO_PAYMENT, null, () -> stripe.v1().paymentIntents().create(payment));
		if (!"succeeded".equals(paid.getStatus())) {
			throw failed(DEMO_PAYMENT, paid.getId(), "The payment is " + paid.getStatus() + ".", null);
		}
		Receipt receipt = receipt(paid);
		log.sent(STRIPE, DEMO_PAYMENT, paid.getId(), true, "Took %s from the test card %s ending in %s."
			.formatted(text(receipt.amount()), receipt.cardBrand(), receipt.cardLast4()));
		return receipt;
	}

	@Override
	public RefundState refundDemo(String paymentIntentId, BigDecimal amount) {
		RefundCreateParams part = RefundCreateParams.builder()
			.setPaymentIntent(paymentIntentId)
			.setAmount(amount.movePointRight(2).longValueExact())
			.putMetadata(DEMO, "true")
			.build();
		RefundState state = state(DEMO_REFUND,
				ask(DEMO_REFUND, paymentIntentId, () -> stripe.v1().refunds().create(part)));
		if (state.status() == RefundState.Status.FAILED) {
			throw failed(DEMO_REFUND, state.refundId(), "The refund failed.", null);
		}
		return state;
	}

	private RefundState state(String action, Refund refund) {
		RefundState.Status status = status(action, refund);
		log.sent(STRIPE, action, refund.getId(), true,
				"Refund of %s: %s.".formatted(text(dollars(refund.getAmount())), refund.getStatus()));
		return new RefundState(refund.getId(), status,
				status == RefundState.Status.FAILED ? failureReason(refund.getFailureReason()) : null);
	}

	private RefundState.Status status(String action, Refund refund) {
		return switch (refund.getStatus()) {
			case "succeeded" -> RefundState.Status.SUCCEEDED;
			// Pending: for example, the money we received is not available yet. Stripe sends it later.
			case "pending", "requires_action" -> RefundState.Status.PROCESSING;
			case "failed", "canceled" -> RefundState.Status.FAILED;
			default -> throw failed(action, refund.getId(),
					"Stripe gave an unexpected state: " + refund.getStatus() + ".", null);
		};
	}

	private static String failureReason(String code) {
		return switch (code == null ? "" : code) {
			case "expired_or_canceled_card" -> "The card has expired or was canceled.";
			case "lost_or_stolen_card" -> "The card can no longer be used.";
			default -> "The bank did not accept the refund.";
		};
	}

	@Override
	public Message read(String body, String signature) {
		Event event;
		try {
			// Also refuses a message that is older than 5 minutes.
			event = stripe.constructEvent(body, signature == null ? "" : signature, webhookSecret);
		}
		catch (SignatureVerificationException | NumberFormatException e) {
			// The library fails with the second one when the time in the signature is not a number.
			throw new InvalidSignatureException("This message was not signed by Stripe.");
		}

		// Read as plain JSON, because the library reads only messages of its own Stripe version.
		JsonNode object = JsonMapper.shared().readTree(event.getDataObjectDeserializer().getRawJson());
		JsonNode notes = object.path("metadata");
		Message other = new Message(event.getId(), Message.Type.OTHER, null, null, null);
		// One Stripe sandbox serves the live site and local copies, and sends each message to all of them.
		if (!appUrl.equals(notes.path(APP_URL).asString(null))) {
			return other;
		}
		String id = object.path("id").asString();
		return switch (event.getType()) {
			case "checkout.session.completed" ->
				new Message(event.getId(), Message.Type.PAGE_PAID, id, paymentId(notes), null);
			case "checkout.session.expired" ->
				new Message(event.getId(), Message.Type.PAGE_CLOSED, id, paymentId(notes), null);
			case "payment_intent.payment_failed" -> new Message(event.getId(), Message.Type.CARD_DECLINED, null,
					paymentId(notes), declineReason(object.path("last_payment_error")));
			// A payment that was sent back whole has no notes on its refund, so it never gets here.
			case "refund.updated", "refund.failed" -> new Message(event.getId(),
					new Message.RefundRef(id, Long.parseLong(notes.path(REFUND_PART_ID).asString()),
							Instant.parse(notes.path(REFUND_ATTEMPT).asString())));
			default -> other;
		};
	}

	private static Long paymentId(JsonNode notes) {
		return Long.valueOf(notes.path(PAYMENT_ID).asString());
	}

	/**
	 * Stripe gives the same page for the same key. The id alone is not enough, because another copy of the app or
	 * a recreated database can use it again.
	 */
	static String pageKey(PageRequest request) {
		// Rounded to microseconds like the database does, so a time that was saved and read back is the same.
		Instant createdAt = request.createdAt().plusNanos(500).truncatedTo(ChronoUnit.MICROS);
		return "payment %d %s %s".formatted(request.paymentId(), createdAt, request.returnUrl());
	}

	/** Stripe asks shops not to repeat every reason. A stolen card, for example, is only "declined". */
	private static String declineReason(JsonNode error) {
		String code = error.path("decline_code").asString(error.path("code").asString(""));
		return switch (code) {
			case "insufficient_funds" -> "The card has insufficient funds.";
			case "expired_card" -> "The card has expired.";
			case "incorrect_cvc", "invalid_cvc" -> "The security code of the card is wrong.";
			case "processing_error" -> "The card could not be processed. Please try again.";
			case "authentication_required", "payment_intent_authentication_failure" ->
				"The bank could not confirm that the card belongs to the customer.";
			default -> "The card was declined.";
		};
	}

	private static Receipt receipt(PaymentIntent paid) {
		Charge.PaymentMethodDetails.Card card = paid.getLatestChargeObject().getPaymentMethodDetails().getCard();
		return new Receipt(paid.getId(), dollars(paid.getAmountReceived()), card.getBrand(), card.getLast4(),
				card.getFingerprint());
	}

	private static BigDecimal dollars(long cents) {
		return BigDecimal.valueOf(cents, 2);
	}

	private static String text(BigDecimal amount) {
		return String.format(Locale.US, "$%,.2f", amount);
	}

	private SessionService sessions() {
		return stripe.v1().checkout().sessions();
	}

	private <T> T ask(String action, String id, Question<T> question) {
		try {
			return question.ask();
		}
		catch (StripeException e) {
			throw failed(action, id, e);
		}
	}

	/** Leaves out Stripe's own words, because they can repeat an email or a part of the key. */
	private ServiceUnavailableException failed(String action, String id, StripeException e) {
		String problem = e instanceof ApiConnectionException ? "Stripe did not answer."
				: "Stripe answered with an error: status %s, code %s, request %s.".formatted(e.getStatusCode(),
						e.getCode(), e.getRequestId());
		ServiceUnavailableException failed = failed(action, id, problem, e.getCause());
		return isUnknownId(e) ? new UnknownIdException(STRIPE, failed.getMessage(), failed.getCause()) : failed;
	}

	private static boolean isUnknownId(StripeException e) {
		return "resource_missing".equals(e.getCode());
	}

	private ServiceUnavailableException failed(String action, String id, String problem, Throwable cause) {
		log.sent(STRIPE, action, id, false, problem);
		return new ServiceUnavailableException(STRIPE, action + ": " + problem, cause);
	}

	private interface Question<T> {

		T ask() throws StripeException;

	}

}
