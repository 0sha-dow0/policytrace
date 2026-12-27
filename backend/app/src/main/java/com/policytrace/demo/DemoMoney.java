package com.policytrace.demo;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.springframework.stereotype.Component;

import com.policytrace.demo.DemoStory.Paid;
import com.policytrace.demo.DemoStory.Refunded;
import com.policytrace.demo.DemoStory.Step;
import com.policytrace.payment.PaymentGateway;
import com.policytrace.payment.PaymentGateway.Receipt;
import com.policytrace.payment.PaymentGateway.RefundState;

/**
 * Makes the payments and refunds of the demo stories at Stripe, before anything is saved. If one fails, the others
 * stay at Stripe. That is test money that nothing here points to.
 */
@Component
class DemoMoney {

	/** The server is small, and nearly all the time is waiting for Stripe. */
	private static final int AT_THE_SAME_TIME = 3;

	/** @param refund null when the story has none */
	record Moved(DemoStory story, List<Receipt> payments, BigDecimal refunded, RefundState refund) {
	}

	private final PaymentGateway gateway;

	DemoMoney(PaymentGateway gateway) {
		this.gateway = gateway;
	}

	/** In the same order as the stories. */
	List<Moved> move(List<DemoStory> stories) {
		// Closing waits for calls that are still running, so none of them writes to the log afterwards.
		try (ExecutorService threads = Executors.newFixedThreadPool(AT_THE_SAME_TIME)) {
			List<Future<Moved>> all = stories.stream().map(story -> threads.submit(() -> move(story))).toList();
			List<Moved> moved = new ArrayList<>();
			try {
				for (Future<Moved> each : all) {
					moved.add(each.get());
				}
			}
			catch (ExecutionException e) {
				all.forEach(each -> each.cancel(false));
				throw e.getCause() instanceof RuntimeException cause ? cause : new IllegalStateException(e.getCause());
			}
			catch (InterruptedException e) {
				all.forEach(each -> each.cancel(false));
				Thread.currentThread().interrupt();
				throw new IllegalStateException("Stopped while waiting for Stripe", e);
			}
			return moved;
		}
	}

	private Moved move(DemoStory story) {
		Iterator<BigDecimal> amounts = story.amounts().iterator();
		List<Receipt> payments = new ArrayList<>();
		BigDecimal refunded = null;
		RefundState refund = null;
		for (Step step : story.steps()) {
			if (step instanceof Paid paid) {
				payments.add(gateway.payDemo(amounts.next(), paid.card(), "Demo data: " + story.name()));
			}
			else if (step instanceof Refunded) {
				refunded = amounts.next();
				refund = gateway.refundDemo(payments.getFirst().paymentIntentId(), refunded);
			}
		}
		return new Moved(story, payments, refunded, refund);
	}

}
