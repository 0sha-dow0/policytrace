package com.policytrace.payment.stripe;

import static com.policytrace.integrationlog.IntegrationLog.STRIPE;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Map;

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
import com.stripe.model.checkout.Session;
import com.stripe.net.RequestOptions;
import com.stripe.param.RefundCreateParams;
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

/** Takes payments on Stripe's hosted page. No other class knows Stripe. */
@Component
class StripeGateway implements PaymentGateway {

	/** Stripe gives our own notes back with each page and in each message. */
	private static final String PAYMENT_ID = "payment_id";

	private static final String APP_URL = "app_url";

	private static final String DOLLARS = "usd";

	/** How long the second of two clicks waits for the page of the first one. */
	private static final Duration PATIENCE = Duration.ofSeconds(8);

	private static final String OPEN_PAGE = "Open payment page";

	private static final String CHECK_PAGE = "Check payment page";

	private static final String CLOSE_PAGE = "Close payment page";

	private static final String SEND_BACK = "Send payment back";

	private final StripeClient stripe;

	private final String webhookSecret;

	private final String appUrl;

	private final IntegrationLog log;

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
		Long paymentId = Long.valueOf(notes.path(PAYMENT_ID).asString());
		return switch (event.getType()) {
			case "checkout.session.completed" ->
				new Message(event.getId(), Message.Type.PAGE_PAID, id, paymentId, null);
			case "checkout.session.expired" ->
				new Message(event.getId(), Message.Type.PAGE_CLOSED, id, paymentId, null);
			case "payment_intent.payment_failed" -> new Message(event.getId(), Message.Type.CARD_DECLINED, null,
					paymentId, declineReason(object.path("last_payment_error")));
			default -> other;
		};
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
		return failed(action, id, problem, e.getCause());
	}

	private ServiceUnavailableException failed(String action, String id, String problem, Throwable cause) {
		log.sent(STRIPE, action, id, false, problem);
		return new ServiceUnavailableException(STRIPE, action + ": " + problem, cause);
	}

	private interface Question<T> {

		T ask() throws StripeException;

	}

}
