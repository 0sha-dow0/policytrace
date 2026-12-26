package com.policytrace.payment;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.policytrace.AppProperties;
import com.policytrace.BusinessClock;
import com.policytrace.auth.AppUser;
import com.policytrace.integrationlog.IntegrationEvents;
import com.policytrace.integrationlog.IntegrationLog;
import com.policytrace.integrationlog.ServiceUnavailableException;
import com.policytrace.ledger.Ledger;
import com.policytrace.ledger.LedgerEntry;
import com.policytrace.payment.PaymentGateway.Message;
import com.policytrace.payment.PaymentGateway.Page;
import com.policytrace.payment.PaymentGateway.PageRequest;
import com.policytrace.payment.PaymentGateway.PageState;
import com.policytrace.payment.PaymentGateway.Receipt;
import com.policytrace.policy.EventType;
import com.policytrace.policy.Policies;
import com.policytrace.policy.Policy;
import com.policytrace.policy.PolicyEvents;
import com.policytrace.policy.PolicyStatus;
import com.policytrace.pricing.AccountSummary;
import com.policytrace.pricing.AccountSummary.LineState;
import com.policytrace.web.ApiException;
import com.policytrace.web.IdempotencyKeys;
import com.policytrace.web.RequestKey;

/**
 * Paying through Stripe's page. The pattern is always the same: save, ask Stripe without a transaction open, save
 * the answer. Every save takes the policy lock first and then looks again, so the message from Stripe, the
 * returning customer and a second click can come in any order. The result is one payment.
 */
@Service
public class PaymentService {

	record Link(long id, String url) {
	}

	/** One payment, as on the policy page. The url is only there while Stripe's page is open. */
	record PaymentView(long id, BigDecimal amount, PaymentStatus status, Instant createdAt, Instant completedAt,
			String cardBrand, String cardLast4, String reason, long policyId, PolicyStatus policyStatus, String url) {
	}

	/** A payment under way. The session id is null when Stripe's answer was never saved. */
	private record UnderWay(PageRequest request, String sessionId) {
	}

	private static final String EXPIRED = "This payment page expired before it was paid.";

	private final PaymentGateway gateway;

	private final Policies policies;

	private final PolicyEvents events;

	private final Ledger ledger;

	private final PaymentRepository payments;

	private final IntegrationEvents log;

	private final IdempotencyKeys keys;

	private final TransactionTemplate transaction;

	private final BusinessClock clock;

	private final String appUrl;

	PaymentService(PaymentGateway gateway, Policies policies, PolicyEvents events, Ledger ledger,
			PaymentRepository payments, IntegrationEvents log, IdempotencyKeys keys, TransactionTemplate transaction,
			BusinessClock clock, AppProperties props) {
		this.gateway = gateway;
		this.policies = policies;
		this.events = events;
		this.ledger = ledger;
		this.payments = payments;
		this.log = log;
		this.keys = keys;
		this.transaction = transaction;
		this.clock = clock;
		this.appUrl = props.url();
	}

	/** Gives the customer a page to pay everything that is open: the page that is still open, or a new one. */
	Link pay(AppUser user, long policyId, RequestKey key) {
		Optional<Link> firstAnswer = keys.find(key, Link.class);
		if (firstAnswer.isPresent()) {
			return firstAnswer.get();
		}

		// Saved before Stripe is asked, so Stripe never knows a payment that we do not.
		UnderWay payment = transaction.execute(status -> {
			Policy policy = policies.lock(user, policyId);
			return underWay(policy, payments.findPending(policyId).orElseGet(() -> reserveOpenLines(policy)));
		});

		Page page;
		if (payment.sessionId() == null) {
			page = open(payment.request());
		}
		else {
			PageState state = gateway.check(payment.sessionId());
			if (state.status() != PageState.Status.OPEN) {
				// Paid: then nothing is left to pay. Closed: then the next round opens a new page.
				save(payment.request().paymentId(), state, EXPIRED, null);
				return pay(user, policyId, key);
			}
			page = new Page(payment.sessionId(), state.url());
		}

		// The customer gets the address only after we have saved which page it is.
		return keys.once(key, HttpStatus.CREATED, Link.class, () -> {
			lockPolicyOf(payment.request().paymentId());
			Payment saved = payments.findById(payment.request().paymentId()).orElseThrow();
			if (!saved.isPending()) {
				throw ApiException.notPossibleNow("This payment page was closed a moment ago. Please try again.");
			}
			saved.pageOpened(page.sessionId());
			return new Link(saved.getId(), page.url());
		});
	}

	/** The state of one payment. While it is under way, Stripe is asked first. */
	PaymentView view(AppUser user, long paymentId) {
		Payment payment = visible(user, paymentId);
		String url = null;
		if (payment.isPending() && payment.getStripeSessionId() != null) {
			PageState state = gateway.check(payment.getStripeSessionId());
			url = state.url();
			// The page asks every few seconds. While nothing happened, there is nothing to lock or save.
			if (state.status() != PageState.Status.OPEN) {
				save(paymentId, state, EXPIRED, null);
			}
		}
		return view(user, paymentId, url);
	}

	/** Handles a message whose signature was checked. After an error nothing is saved, so Stripe sends it again. */
	void receive(Message message) {
		Optional<Payment> known = find(message);
		if (message.type() == Message.Type.OTHER || known.isEmpty()) {
			log.ignored(IntegrationLog.STRIPE, message.type().name(), message.id(),
					known.isEmpty() ? "Not about one of our payments" : "Nothing to do for this kind of message");
			return;
		}
		long paymentId = known.get().getId();
		if (message.type() == Message.Type.CARD_DECLINED) {
			saveDeclinedCard(paymentId, message);
			return;
		}
		PageState state = gateway.check(message.sessionId());
		if (message.type() == Message.Type.PAGE_PAID && state.status() != PageState.Status.PAID) {
			throw new IllegalStateException("Stripe's message says paid, but its answer says " + state.status() + ".");
		}
		save(paymentId, state, EXPIRED, message);
	}

	/**
	 * To call before any change to what the customer owes, so nobody pays an old amount (SPEC 9). Asks Stripe, so
	 * no transaction may be open. Afterwards, call {@link #checkNoOpenPage} inside the change.
	 *
	 * @param reason what the customer reads about the closed page
	 * @return false when the customer was faster. The payment is then recorded
	 * @throws ServiceUnavailableException when Stripe does not answer. Then nothing may be changed
	 */
	public boolean closeOpenPage(long policyId, String reason) {
		Optional<UnderWay> open = transaction.execute(status -> {
			Policy policy = policies.lock(policyId);
			return payments.findPending(policyId).map(payment -> underWay(policy, payment));
		});
		if (open.isEmpty()) {
			return true;
		}
		PageRequest request = open.get().request();
		// Without a session id we never saw Stripe's answer. Asking again gives the same page, so it can be closed.
		String sessionId = open.get().sessionId() != null ? open.get().sessionId() : gateway.open(request).sessionId();
		PageState state = gateway.close(sessionId);
		save(request.paymentId(), state, reason, null);
		return state.status() != PageState.Status.PAID;
	}

	/** Inside the change itself: the customer may have opened a new page a moment ago. */
	@Transactional(propagation = Propagation.MANDATORY)
	public void checkNoOpenPage(long policyId) {
		if (payments.findPending(policyId).isPresent()) {
			throw ApiException.notPossibleNow("The customer opened the payment page a moment ago. Please try again.");
		}
	}

	private Payment reserveOpenLines(Policy policy) {
		List<LedgerEntry> lines = ledger.openLines(policy.getId());
		BigDecimal amount = AccountSummary.of(
				lines.stream().map(line -> new AccountSummary.Line(line.amount(), LineState.OPEN)).toList(),
				BigDecimal.ZERO, BigDecimal.ZERO)
			.amountDue();
		if (amount.signum() == 0) {
			throw ApiException.notPossibleNow(policy.getStatus() == PolicyStatus.AWAITING_SIGNATURE
					? "Please sign the policy first. There is nothing to pay yet." : "There is nothing to pay.");
		}
		return payments.save(new Payment(policy.getId(), amount,
				lines.stream().map(LedgerEntry::id).collect(Collectors.toSet()), clock.now()));
	}

	private UnderWay underWay(Policy policy, Payment payment) {
		return new UnderWay(new PageRequest(payment.getId(), payment.getCreatedAt(), payment.getAmount(),
				policy.title(), policy.getCustomer().getContactEmail(), appUrl + "/payments/" + payment.getId()),
				payment.getStripeSessionId());
	}

	private Page open(PageRequest request) {
		try {
			return gateway.open(request);
		}
		catch (ServiceUnavailableException e) {
			transaction.executeWithoutResult(status -> {
				lockPolicyOf(request.paymentId());
				Payment payment = payments.findById(request.paymentId()).orElseThrow();
				// Another click may have opened the page in the meantime.
				if (payment.isPending() && payment.getStripeSessionId() == null) {
					payment.failed("Stripe did not answer, so the payment page did not open.", clock.now());
				}
			});
			throw e;
		}
	}

	/**
	 * Saves what Stripe says about a page. Every way to learn about a payment ends here.
	 *
	 * @param closedReason what the customer reads when the page turns out to be closed
	 * @param message the message that made us ask, or null
	 */
	private void save(long paymentId, PageState page, String closedReason, Message message) {
		boolean saved = transaction.execute(status -> save(paymentId, page, closedReason, message, false));
		if (!saved) {
			// Money we must not keep. If we stop here, or a message arrives twice, Stripe is asked again, and it
			// sends the money back only once.
			gateway.sendBack(page.receipt().paymentIntentId());
			transaction.execute(status -> save(paymentId, page, closedReason, message, true));
		}
	}

	/** @return false when the money must be sent back first. Then nothing was saved */
	private boolean save(long paymentId, PageState page, String closedReason, Message message, boolean sentBack) {
		Policy policy = lockPolicyOf(paymentId);
		Payment payment = payments.findById(paymentId).orElseThrow();
		boolean newMoney = page.status() == PageState.Status.PAID && !payment.has(page.receipt());
		boolean counts = payment.isPending() && policy.getStatus() != PolicyStatus.WITHDRAWN;
		if (newMoney && !counts && !sentBack) {
			return false;
		}
		if (message != null && !log.received(IntegrationLog.STRIPE, message.type().name(), message.id(),
				"Payment " + paymentId)) {
			return true;
		}
		if (newMoney && sentBack) {
			saveSentBack(policy, payment, page.receipt());
		}
		else if (newMoney) {
			saveSucceeded(policy, payment, page.receipt());
		}
		else if (page.status() == PageState.Status.CLOSED && payment.isPending()) {
			payment.closed(closedReason, clock.now());
			event(payment, EventType.PAYMENT_CLOSED, closedReason);
		}
		return true;
	}

	private void saveSucceeded(Policy policy, Payment payment, Receipt receipt) {
		if (receipt.amount().compareTo(payment.getAmount()) != 0) {
			throw new IllegalStateException("Stripe reports " + receipt.amount() + " for payment " + payment.getId()
					+ ", but our amount is " + payment.getAmount() + ".");
		}
		payment.succeeded(receipt, clock.now());
		policy.paid();
		event(payment, EventType.PAID, null);
	}

	private void saveSentBack(Policy policy, Payment payment, Receipt receipt) {
		String why = "This payment page was already closed.";
		if (policy.getStatus() == PolicyStatus.WITHDRAWN) {
			why = "The policy was withdrawn before this payment arrived.";
		}
		else if (payments.existsByPolicyIdAndStatus(policy.getId(), PaymentStatus.SUCCEEDED)) {
			why = "You had already paid.";
		}
		String reason = why + " The whole amount was sent back to your card.";
		payment.sentBack(receipt, reason, clock.now());
		event(payment, EventType.PAYMENT_SENT_BACK, reason);
	}

	private void saveDeclinedCard(long paymentId, Message message) {
		transaction.executeWithoutResult(status -> {
			lockPolicyOf(paymentId);
			Payment payment = payments.findById(paymentId).orElseThrow();
			if (log.received(IntegrationLog.STRIPE, message.type().name(), message.id(), "Payment " + paymentId)) {
				String reason = message.declineReason() == null ? "The card was declined." : message.declineReason();
				event(payments.save(payment.declinedCard(reason, clock.now())), EventType.PAYMENT_DECLINED, reason);
			}
		});
	}

	private void event(Payment payment, EventType type, String reason) {
		events.byService(payment.getPolicyId(), type, IntegrationLog.STRIPE, reason,
				Map.of("payment", payment.getId(), "amount", payment.getAmount()));
	}

	/** Everyone who changes a payment holds this lock, so the payment is always read after it. */
	private Policy lockPolicyOf(long paymentId) {
		return policies.lock(payments.findPolicyId(paymentId).orElseThrow());
	}

	/** By the page. Only a message about a declined card has no page, so there our own id has to do. */
	private Optional<Payment> find(Message message) {
		if (message.sessionId() != null) {
			return payments.findFirstByStripeSessionIdOrderById(message.sessionId());
		}
		return message.type() == Message.Type.CARD_DECLINED && message.paymentId() != null
				? payments.findById(message.paymentId()) : Optional.empty();
	}

	private Payment visible(AppUser user, long paymentId) {
		Payment payment = payments.findById(paymentId).orElseThrow(ApiException::notFound);
		policies.visible(user, payment.getPolicyId());
		return payment;
	}

	private PaymentView view(AppUser user, long paymentId, String url) {
		return transaction.execute(status -> {
			Payment payment = payments.findById(paymentId).orElseThrow();
			Policy policy = policies.visible(user, payment.getPolicyId());
			return new PaymentView(paymentId, payment.getAmount(), payment.getStatus(), payment.getCreatedAt(),
					payment.getCompletedAt(), payment.getCardBrand(), payment.getCardLast4(),
					payment.getFailureReason(), policy.getId(), policy.statusOn(clock.today()), url);
		});
	}

}
