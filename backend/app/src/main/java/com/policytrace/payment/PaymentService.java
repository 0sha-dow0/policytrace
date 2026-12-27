package com.policytrace.payment;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import io.swagger.v3.oas.annotations.media.Schema;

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
import com.policytrace.policy.Policies;
import com.policytrace.policy.Policy;
import com.policytrace.policy.PolicyStatus;
import com.policytrace.pricing.Total;
import com.policytrace.web.ApiException;
import com.policytrace.web.IdempotencyKeys;
import com.policytrace.web.RequestKey;

/**
 * Paying through Stripe's page. The pattern is always the same: save, ask Stripe without a transaction open, save
 * the answer. {@link StripeAnswers} does the last part.
 */
@Service
public class PaymentService {

	@Schema(name = "PaymentLink")
	record Link(long id, String url) {
	}

	/** One payment, as on the policy page. The url is only there for the customer, while the page is open. */
	record PaymentView(long id, BigDecimal amount, PaymentStatus status, Instant createdAt, Instant completedAt,
			String cardBrand, String cardLast4, String reason, long policyId, PolicyStatus policyStatus, String url) {
	}

	/** A payment under way. The session id is null when we never heard Stripe's answer. */
	private record UnderWay(PageRequest request, String sessionId) {
	}

	private static final String EXPIRED = "This payment page expired before it was paid.";

	private final PaymentGateway gateway;

	private final StripeAnswers answers;

	private final OneAtATime oneAtATime;

	private final Policies policies;

	private final Ledger ledger;

	private final PaymentRepository payments;

	private final IntegrationEvents log;

	private final IdempotencyKeys keys;

	private final TransactionTemplate transaction;

	private final BusinessClock clock;

	private final String appUrl;

	PaymentService(PaymentGateway gateway, StripeAnswers answers, OneAtATime oneAtATime, Policies policies,
			Ledger ledger, PaymentRepository payments, IntegrationEvents log, IdempotencyKeys keys,
			TransactionTemplate transaction, BusinessClock clock, AppProperties props) {
		this.gateway = gateway;
		this.answers = answers;
		this.oneAtATime = oneAtATime;
		this.policies = policies;
		this.ledger = ledger;
		this.payments = payments;
		this.log = log;
		this.keys = keys;
		this.transaction = transaction;
		this.clock = clock;
		this.appUrl = props.url();
	}

	/** Gives the customer the one page where they can pay everything that is open. */
	Link pay(AppUser user, long policyId, RequestKey key) {
		return oneAtATime.run(policyId,
				() -> keys.find(key, Link.class).orElseGet(() -> openPage(user, policyId, key)));
	}

	private Link openPage(AppUser user, long policyId, RequestKey key) {
		// 1. Save the payment. Stripe must never know one that we do not.
		UnderWay payment = transaction.execute(status -> {
			Policy policy = policies.lock(user, policyId);
			return underWay(policy, payments.findPending(policyId).orElseGet(() -> reserveOpenLines(policy)));
		});

		// 2. Ask Stripe for its page.
		Optional<Page> page = payment.sessionId() == null ? askForPage(policyId, payment.request())
				: findOpenPage(payment);
		if (page.isEmpty()) {
			// The payment has changed. Look again: maybe it has a page now, needs a new one, or is already paid.
			return openPage(user, policyId, key);
		}

		// 3. Save which page it is. Only then the customer gets the address.
		return keys.once(key, HttpStatus.CREATED, Link.class, () -> {
			policies.lock(policyId);
			Payment saved = payments.findById(payment.request().paymentId()).orElseThrow();
			if (!saved.isPending()) {
				throw ApiException.notPossibleNow("This payment page was closed a moment ago. Please try again.");
			}
			saved.pageOpened(page.get().sessionId());
			return new Link(saved.getId(), page.get().url());
		});
	}

	/** Reserves all open lines for a new payment. The amount is the sum of exactly these lines. */
	private Payment reserveOpenLines(Policy policy) {
		List<LedgerEntry> lines = ledger.openLines(policy.getId());
		BigDecimal amount = Total.of(lines.stream().map(LedgerEntry::amount).toList());
		if (amount.signum() <= 0) {
			throw ApiException.notPossibleNow(policy.getStatus() == PolicyStatus.AWAITING_SIGNATURE
					? "Please sign the policy first. There is nothing to pay yet." : "There is nothing to pay.");
		}
		if (ledger.summary(policy.getId()).tooSmallToPay()) {
			throw ApiException
				.notPossibleNow("This amount is too small to pay by card. It is added to your next payment.");
		}
		return payments.save(new Payment(policy.getId(), amount,
				lines.stream().map(LedgerEntry::id).collect(Collectors.toSet()), clock.shownTime()));
	}

	/**
	 * For demo data: saves money that was taken at Stripe before, without its page.
	 *
	 * @throws IllegalStateException when it is not exactly what is open now
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public void saveDemo(long policyId, Receipt receipt) {
		Payment payment = reserveOpenLines(policies.lock(policyId)).markDemo();
		answers.save(payment.getId(), new PageState(PageState.Status.PAID, null, receipt), null, null);
	}

	/** Empty when another copy of the server got the page while we heard nothing. */
	private Optional<Page> askForPage(long policyId, PageRequest request) {
		try {
			return Optional.of(gateway.open(request));
		}
		catch (ServiceUnavailableException e) {
			boolean hasPage = transaction.execute(status -> {
				policies.lock(policyId);
				Payment payment = payments.findById(request.paymentId()).orElseThrow();
				if (payment.isPending() && payment.getStripeSessionId() == null) {
					payment.failed("The payment page could not be opened.", clock.now());
				}
				return payment.isPending();
			});
			if (hasPage) {
				return Optional.empty();
			}
			throw e;
		}
	}

	/** Empty when the page was paid or has expired. That is saved. */
	private Optional<Page> findOpenPage(UnderWay payment) {
		PageState state = gateway.check(payment.sessionId());
		if (state.status() == PageState.Status.OPEN) {
			return Optional.of(new Page(payment.sessionId(), state.url()));
		}
		answers.save(payment.request().paymentId(), state, EXPIRED, null);
		return Optional.empty();
	}

	/** The state of one payment. While it is under way, Stripe is asked first. */
	PaymentView view(AppUser user, long paymentId) {
		Payment payment = payments.findById(paymentId).orElseThrow(ApiException::notFound);
		policies.visible(user, payment.getPolicyId());
		String url = null;
		if (payment.isPending() && payment.getStripeSessionId() != null) {
			PageState state = gateway.check(payment.getStripeSessionId());
			if (state.status() != PageState.Status.OPEN) {
				answers.save(paymentId, state, EXPIRED, null);
			}
			else if (!user.isBroker()) {
				url = state.url();
			}
		}
		return view(user, paymentId, url);
	}

	/**
	 * For the comparison with Stripe: the same as when the customer comes back, for example because a message got lost.
	 * Only a payment under way can change.
	 */
	public void checkAtStripe(long paymentId) {
		Payment payment = payments.findById(paymentId).orElseThrow(ApiException::notFound);
		if (!payment.isPending() || payment.getStripeSessionId() == null) {
			return;
		}
		PageState state = gateway.check(payment.getStripeSessionId());
		// Another amount than ours is never saved. It stays a difference, so a person looks at it.
		boolean wrongAmount = state.receipt() != null && state.receipt().amount().compareTo(payment.getAmount()) != 0;
		if (state.status() != PageState.Status.OPEN && !wrongAmount) {
			answers.save(paymentId, state, EXPIRED, null);
		}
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

	/** Handles a message whose signature was checked. After an error nothing is saved, so Stripe sends it again. */
	void receive(Message message) {
		Optional<Payment> known = find(message);
		if (message.type() == Message.Type.OTHER || known.isEmpty()) {
			log.ignored(IntegrationLog.STRIPE, message.type().name(), message.id(),
					// Demo payments are ours too, but nothing waits for a message about them.
					message.type() == Message.Type.OTHER ? "Nothing to do for this message"
							: "Not about one of our payments");
			return;
		}
		long paymentId = known.get().getId();
		if (message.type() == Message.Type.CARD_DECLINED) {
			answers.saveDeclinedCard(paymentId, message);
			return;
		}
		PageState state = gateway.check(message.sessionId());
		if (message.type() == Message.Type.PAGE_PAID && state.status() != PageState.Status.PAID) {
			throw new IllegalStateException("Stripe's message says paid, but its answer says " + state.status() + ".");
		}
		answers.save(paymentId, state, EXPIRED, message);
	}

	/** By the page. Only a message about a declined card has no page, so there our own id has to do. */
	private Optional<Payment> find(Message message) {
		if (message.sessionId() != null) {
			return payments.findFirstByStripeSessionIdOrderById(message.sessionId());
		}
		return message.type() == Message.Type.CARD_DECLINED && message.paymentId() != null
				? payments.findById(message.paymentId()) : Optional.empty();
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
		return oneAtATime.run(policyId, () -> {
			Optional<UnderWay> open = transaction.execute(status -> {
				Policy policy = policies.lock(policyId);
				return payments.findPending(policyId).map(payment -> underWay(policy, payment));
			});
			if (open.isEmpty()) {
				return true;
			}
			PageRequest request = open.get().request();
			// Without a session id, asking again gives the same page. Then we know what to close.
			String sessionId = open.get().sessionId() == null ? gateway.open(request).sessionId()
					: open.get().sessionId();
			PageState state = gateway.close(sessionId);
			answers.save(request.paymentId(), state, reason, null);
			return state.status() != PageState.Status.PAID;
		});
	}

	/** Inside the change itself: the customer may have opened a new page a moment ago. */
	@Transactional(propagation = Propagation.MANDATORY)
	public void checkNoOpenPage(long policyId) {
		if (payments.findPending(policyId).isPresent()) {
			throw ApiException.notPossibleNow("The customer opened the payment page a moment ago. Please try again.");
		}
	}

	private UnderWay underWay(Policy policy, Payment payment) {
		return new UnderWay(new PageRequest(payment.getId(), payment.getCreatedAt(), payment.getAmount(),
				policy.title(), policy.getCustomer().getContactEmail(), appUrl + "/payments/" + payment.getId()),
				payment.getStripeSessionId());
	}

}
