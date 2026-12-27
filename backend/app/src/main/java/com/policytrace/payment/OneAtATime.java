package com.policytrace.payment;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.policytrace.integrationlog.IntegrationLog;
import com.policytrace.integrationlog.ServiceUnavailableException;

/**
 * Asking Stripe to do something for a policy happens one after the other: opening and closing its payment page, and
 * sending a refund. A second click waits here, without a database connection, and then finds what the first one did.
 *
 * <p>This lives in the memory of one server, which is all we have. It is only about good answers, not about
 * safety: with two servers, the database would still allow just one payment under way.
 */
@Component
public class OneAtATime {

	/** A fixed number, so nothing has to be cleaned up. Policies that share a lock only wait a little longer. */
	private final ReentrantLock[] locks = Stream.generate(ReentrantLock::new).limit(64).toArray(ReentrantLock[]::new);

	private final Duration longestWait;

	/** Longer than one slow answer from Stripe, repeats included. */
	@Autowired
	OneAtATime() {
		this(Duration.ofSeconds(20));
	}

	OneAtATime(Duration longestWait) {
		this.longestWait = longestWait;
	}

	/** @throws ServiceUnavailableException when the others take too long. Then nothing was done */
	public <T> T run(long policyId, Supplier<T> work) {
		ReentrantLock lock = lockOf(policyId);
		acquire(lock);
		try {
			return work.get();
		}
		finally {
			lock.unlock();
		}
	}

	/** For the demo reset, which must not meet a payment or a refund halfway. Waits for all of them. */
	public void runAlone(Runnable work) {
		List<ReentrantLock> held = new ArrayList<>();
		try {
			for (ReentrantLock lock : locks) {
				acquire(lock);
				held.add(lock);
			}
			work.run();
		}
		finally {
			held.forEach(ReentrantLock::unlock);
		}
	}

	/** For tests, which must know that the second request has arrived. */
	public boolean someoneIsWaiting(long policyId) {
		return lockOf(policyId).hasQueuedThreads();
	}

	private ReentrantLock lockOf(long policyId) {
		return locks[Math.floorMod(policyId, locks.length)];
	}

	private void acquire(ReentrantLock lock) {
		boolean acquired = false;
		try {
			acquired = lock.tryLock(longestWait.toMillis(), TimeUnit.MILLISECONDS);
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		if (!acquired) {
			throw new ServiceUnavailableException(IntegrationLog.STRIPE,
					"Another request for this policy is still waiting for Stripe", null);
		}
	}

}
