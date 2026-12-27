package com.policytrace.reconciliation;

import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.springframework.stereotype.Service;

import com.policytrace.BusinessClock;
import com.policytrace.integrationlog.IntegrationLog;
import com.policytrace.payment.PaymentGateway;
import com.policytrace.payment.PaymentGateway.Facts;
import com.policytrace.payment.PaymentGateway.UnknownIdException;
import com.policytrace.payment.PaymentService;
import com.policytrace.payment.PaymentStatus;
import com.policytrace.reconciliation.OurRecords.OurPayment;
import com.policytrace.refund.RefundService;

/** Compares our payments and refunds with Stripe (SPEC 9). It never writes to the ledger. */
@Service
class Reconciliation {

	private final OurRecords records;

	private final PaymentGateway gateway;

	private final PaymentService payments;

	private final RefundService refunds;

	private final IntegrationLog log;

	private final BusinessClock clock;

	Reconciliation(OurRecords records, PaymentGateway gateway, PaymentService payments, RefundService refunds,
			IntegrationLog log, BusinessClock clock) {
		this.records = records;
		this.gateway = gateway;
		this.payments = payments;
		this.refunds = refunds;
		this.log = log;
		this.clock = clock;
	}

	/** Ours is read first. Then no transaction is open while Stripe is asked. */
	Comparison compare() {
		List<OurPayment> ours = records.read();
		Map<String, Facts> stripe = gateway.lookUp(stripeIds(ours, false), stripeIds(ours, true));
		Comparison comparison = Comparison.of(clock.now(), ours, stripe);
		log.sent(IntegrationLog.STRIPE, "Compare with Stripe", null, true, comparison.summary());
		return comparison;
	}

	private static List<String> stripeIds(List<OurPayment> ours, boolean pending) {
		return ours.stream()
			.filter(payment -> (payment.status() == PaymentStatus.PENDING) == pending)
			.map(OurPayment::stripeId)
			.filter(Objects::nonNull)
			.toList();
	}

	/** Asks Stripe about one record and saves the answer, in the same way as everywhere else. */
	void check(Comparison.Kind kind, long id) {
		try {
			switch (kind) {
				case PAYMENT -> payments.checkAtStripe(id);
				case REFUND -> refunds.checkAtStripe(id);
			}
		}
		catch (UnknownIdException e) {
			// Stripe did answer. There is nothing to save, and the row still says that Stripe does not know it.
		}
	}

}
