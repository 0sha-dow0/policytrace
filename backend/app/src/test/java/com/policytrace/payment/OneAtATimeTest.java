package com.policytrace.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;

import com.policytrace.integrationlog.IntegrationLog;
import com.policytrace.integrationlog.ServiceUnavailableException;

class OneAtATimeTest {

	/** So that a hanging Stripe cannot use up all threads of the small server. */
	@Test
	void nobodyWaitsForeverAndNothingIsDoneAfterThat() {
		OneAtATime oneAtATime = new OneAtATime(Duration.ofMillis(1));

		oneAtATime.run(7, () -> {
			CompletableFuture<?> second = CompletableFuture.supplyAsync(() -> oneAtATime.run(7, () -> "done"));
			assertThatThrownBy(second::join).hasCauseInstanceOf(ServiceUnavailableException.class)
				.satisfies(e -> assertThat(((ServiceUnavailableException) e.getCause()).service())
					.isEqualTo(IntegrationLog.STRIPE));
			return null;
		});
	}

	@Test
	void anotherPolicyDoesNotWait() {
		OneAtATime oneAtATime = new OneAtATime(Duration.ofMillis(1));

		String other = oneAtATime.run(7,
				() -> CompletableFuture.supplyAsync(() -> oneAtATime.run(8, () -> "done")).join());

		assertThat(other).isEqualTo("done");
	}

	@Test
	void afterAFailureTheNextOneCanStart() {
		OneAtATime oneAtATime = new OneAtATime(Duration.ofMillis(1));
		assertThatThrownBy(() -> oneAtATime.run(7, () -> {
			throw new IllegalStateException("failed");
		})).hasMessage("failed");

		assertThat(CompletableFuture.supplyAsync(() -> oneAtATime.run(7, () -> "done")).join()).isEqualTo("done");
	}

}
