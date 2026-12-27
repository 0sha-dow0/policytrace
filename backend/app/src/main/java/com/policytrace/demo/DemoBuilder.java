package com.policytrace.demo;

import java.util.Iterator;
import java.util.UUID;

import jakarta.persistence.EntityManager;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.policytrace.BusinessClock;
import com.policytrace.auth.AppUser;
import com.policytrace.auth.UserAccount;
import com.policytrace.cancellation.CancellationRequest;
import com.policytrace.cancellation.PolicyCancellation;
import com.policytrace.customer.Customer;
import com.policytrace.customer.CustomerService;
import com.policytrace.demo.DemoMoney.Moved;
import com.policytrace.demo.DemoStory.Added;
import com.policytrace.demo.DemoStory.Cancelled;
import com.policytrace.demo.DemoStory.Corrected;
import com.policytrace.demo.DemoStory.Paid;
import com.policytrace.demo.DemoStory.Refunded;
import com.policytrace.demo.DemoStory.Signed;
import com.policytrace.demo.DemoStory.Step;
import com.policytrace.payment.PaymentGateway.Receipt;
import com.policytrace.payment.PaymentService;
import com.policytrace.policy.AddedCoverages;
import com.policytrace.policy.Corrections;
import com.policytrace.policy.DateCorrections;
import com.policytrace.policy.NewPolicy;
import com.policytrace.policy.Policies;
import com.policytrace.policy.PolicyIssuer;
import com.policytrace.policy.PolicyPage;
import com.policytrace.policy.PolicyViews;
import com.policytrace.pricing.AddOn;
import com.policytrace.pricing.CancelledBy;
import com.policytrace.refund.RefundService;
import com.policytrace.signing.SignatureStatus;
import com.policytrace.signing.SigningService;
import com.policytrace.web.RequestKey;

/** Saves one demo story, each step on its day, with the same services that people use. */
@Component
@Transactional(propagation = Propagation.MANDATORY)
class DemoBuilder {

	private final CustomerService customers;

	private final PolicyIssuer issuer;

	private final SigningService signing;

	private final PaymentService payments;

	private final AddedCoverages coverages;

	private final Corrections corrections;

	private final DateCorrections dates;

	private final PolicyCancellation cancellation;

	private final RefundService refunds;

	private final Policies policies;

	private final PolicyViews views;

	private final EntityManager entityManager;

	private final BusinessClock clock;

	DemoBuilder(CustomerService customers, PolicyIssuer issuer, SigningService signing, PaymentService payments,
			AddedCoverages coverages, Corrections corrections, DateCorrections dates, PolicyCancellation cancellation,
			RefundService refunds, Policies policies, PolicyViews views, EntityManager entityManager,
			BusinessClock clock) {
		this.customers = customers;
		this.issuer = issuer;
		this.signing = signing;
		this.payments = payments;
		this.coverages = coverages;
		this.corrections = corrections;
		this.dates = dates;
		this.cancellation = cancellation;
		this.refunds = refunds;
		this.policies = policies;
		this.views = views;
		this.entityManager = entityManager;
		this.clock = clock;
	}

	void build(AppUser broker, String passwordHash, Moved money) {
		DemoStory story = money.story();
		UserAccount login = customers.save(
				new Customer(story.name(), story.type(), story.annualSales(), story.email()), passwordHash);
		AppUser customer = new AppUser(login.getId(), login.getEmail(), login.getRole(), login.getCustomerId());
		NewPolicy start = new NewPolicy(login.getCustomerId(), DemoStory.LIMIT, story.start(), story.addOns());
		PolicyPage page = clock.on(story.start(), () -> issuer.issue(broker, start, key(broker)));
		Iterator<Receipt> receipts = money.payments().iterator();
		for (Step step : story.steps()) {
			forget();
			PolicyPage before = page;
			page = clock.on(step.day(), () -> {
				take(step, before, broker, customer, money, receipts);
				return views.page(policies.visible(broker, before.id()));
			});
		}
		forget();
	}

	private void take(Step step, PolicyPage policy, AppUser broker, AppUser customer, Moved money,
			Iterator<Receipt> receipts) {
		switch (step) {
			case Signed signed -> sign(customer, policy);
			case Paid paid -> payments.saveDemo(policy.id(), receipts.next());
			case Added added -> {
				PolicyPage unsigned = coverages.add(broker, policy.id(), policy.version(), added.addOn(), added.day(),
						key(broker));
				forget();
				sign(customer, unsigned);
			}
			case Corrected corrected -> {
				long coverage = coverage(policy, corrected.addOn());
				corrections.correct(broker, policy.id(), policy.version(), corrected.reason(), key(broker),
						current -> dates.workOut(current, coverage, corrected.startsOn()));
			}
			case Cancelled cancelled -> cancellation.cancel(broker, policy.id(), new CancellationRequest(cancelled.day(),
					CancelledBy.CUSTOMER, policy.version(), cancelled.reason()), key(broker));
			case Refunded refunded -> refunds.saveDemo(customer, policy.id(), money.refunded(), money.refund());
		}
	}

	private void sign(AppUser customer, PolicyPage policy) {
		signing.signedForDemo(customer, policy.documents()
			.stream()
			.filter(document -> document.signature() != null
					&& document.signature().status() == SignatureStatus.PENDING)
			.findFirst()
			.orElseThrow()
			.id());
	}

	private static long coverage(PolicyPage policy, AddOn addOn) {
		return policy.coverages()
			.stream()
			.filter(coverage -> coverage.code().equals(addOn.name()))
			.findFirst()
			.orElseThrow()
			.id();
	}

	/** Normally each action has its own transaction and reads everything anew. Here all of them share one. */
	private void forget() {
		entityManager.flush();
		entityManager.clear();
	}

	private static RequestKey key(AppUser broker) {
		return new RequestKey(broker.id(), UUID.randomUUID().toString(), "Demo data");
	}

}
