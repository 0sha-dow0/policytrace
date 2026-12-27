package com.policytrace.ledger;

import static com.policytrace.ledger.LedgerTest.FROM_JUN_15;
import static com.policytrace.ledger.LedgerTest.FROM_JUN_8;
import static com.policytrace.ledger.LedgerTest.JUN_15;
import static com.policytrace.ledger.LedgerTest.JUN_20;
import static com.policytrace.ledger.LedgerTest.JUN_8;
import static com.policytrace.ledger.LedgerTest.TODAY;
import static com.policytrace.ledger.LedgerTest.correction;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import com.policytrace.IntegrationTest;
import com.policytrace.pricing.Charge;
import com.policytrace.pricing.DateCorrection;

/**
 * Two people at the same moment. No sleeps: the test holds a database lock, waits until the database says that
 * the others are waiting for it, and only then lets them go.
 */
@IntegrationTest
class LedgerConcurrencyTest {

	@Autowired
	Ledger ledger;

	@Autowired
	TransactionTemplate transaction;

	@Autowired
	JdbcClient jdbc;

	final ExecutorService people = Executors.newFixedThreadPool(2);

	TestPolicy policy;

	long addOn;

	LedgerEntry charge;

	@BeforeEach
	void aPolicyWithOneCharge() {
		policy = new TestPolicy(jdbc);
		addOn = policy.addOn();
		long version = policy.version(addOn, JUN_15);
		long event = policy.event("COVERAGE_ADDED");
		charge = transaction.execute(status -> ledger.post(policy.id, version, event, EntryType.ENDORSEMENT,
				Charge.charge(FROM_JUN_15), TODAY));
	}

	@AfterEach
	void stopThreads() throws InterruptedException {
		people.shutdownNow();
		assertThat(people.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
	}

	/** Both were calculated from the $1,000.00 charge. The second one must not reverse it again. */
	@Test
	void twoCorrectionsOfTheSameCoverage() throws Exception {
		List<Throwable> failures = atTheSameMoment(
				() -> correct(correction(FROM_JUN_15, JUN_8), JUN_8),
				() -> correct(correction(FROM_JUN_15, JUN_20), JUN_20));

		assertThat(failures).singleElement().isInstanceOf(LedgerConflictException.class);
		assertThat(ledger.entries(policy.id)).extracting(LedgerEntry::type)
			.containsExactly(EntryType.ENDORSEMENT, EntryType.REVERSAL, EntryType.REBILL);
		assertThat(jdbc.sql("select count(*) from coverage_versions where coverage_id = ?")
			.param(addOn)
			.query(Long.class)
			.single()).as("the version of the refused correction is gone too").isEqualTo(2);
	}

	@Test
	void twoReversalsOfTheSameEntry() throws Exception {
		Callable<?> reverse = () -> transaction.execute(
				status -> ledger.reverse(policy.id, charge.id(), policy.event("WITHDRAWN"), TODAY));

		List<Throwable> failures = atTheSameMoment(reverse, reverse);

		assertThat(failures).singleElement().isInstanceOf(LedgerConflictException.class);
		assertThat(ledger.entries(policy.id)).extracting(LedgerEntry::type)
			.containsExactly(EntryType.ENDORSEMENT, EntryType.REVERSAL);
	}

	/** Only the lock prevents this one. The database has no rule against a second charge. */
	@Test
	void twoFirstChargesOfTheSameCoverage() throws Exception {
		long uncharged = policy.secondAddOn();
		long version = policy.version(uncharged, JUN_8);
		Callable<?> add = () -> transaction.execute(status -> ledger.post(policy.id, version,
				policy.event("COVERAGE_ADDED"), EntryType.ENDORSEMENT, Charge.charge(FROM_JUN_8), TODAY));

		List<Throwable> failures = atTheSameMoment(add, add);

		assertThat(failures).singleElement().isInstanceOf(LedgerConflictException.class);
		assertThat(ledger.entries(policy.id)).hasSize(2);
	}

	/** The same cancellation sent twice must not give the money back twice. */
	@Test
	void twoCreditsForTheSameCoverage() throws Exception {
		Callable<?> credit = () -> transaction.execute(status -> ledger.post(policy.id, charge.coverageVersionId(),
				policy.event("CANCELLED"), EntryType.CANCELLATION_CREDIT, Charge.credit(FROM_JUN_15), TODAY));

		List<Throwable> failures = atTheSameMoment(credit, credit);

		assertThat(failures).singleElement().isInstanceOf(LedgerConflictException.class);
		assertThat(ledger.entries(policy.id)).hasSize(2);
	}

	/** Without the ledger code and its lock, the database alone refuses a second reversal. */
	@Test
	void twoReversalsWrittenPastTheLedgerCode() throws Exception {
		Future<?> second = transaction.execute(status -> {
			insertReversal();
			Future<?> other = people.submit(this::insertReversal);
			waitUntilBlocked(1);
			return other;
		});

		assertThat(failureOf(second)).isInstanceOf(DuplicateKeyException.class)
			.hasMessageContaining("ledger_entries_reverses_id_key");
		assertThat(ledger.entries(policy.id)).hasSize(2);
	}

	/** Runs both against a locked policy, so they are both waiting when the lock is released. */
	private List<Throwable> atTheSameMoment(Callable<?> one, Callable<?> two) throws InterruptedException {
		List<Future<?>> both = transaction.execute(status -> {
			jdbc.sql("select id from policies where id = ? for no key update")
				.param(policy.id)
				.query(Long.class)
				.single();
			List<Future<?>> started = List.of(people.submit(one), people.submit(two));
			waitUntilBlocked(2);
			return started;
		});
		List<Throwable> failures = new ArrayList<>();
		for (Future<?> person : both) {
			Throwable failure = failureOf(person);
			if (failure != null) {
				failures.add(failure);
			}
		}
		return failures;
	}

	private void waitUntilBlocked(int expected) {
		Instant deadline = Instant.now().plus(Duration.ofSeconds(20));
		int blocked;
		do {
			assertThat(Instant.now()).as("%d transactions should be waiting for a lock", expected).isBefore(deadline);
			blocked = jdbc.sql("select count(distinct pid) from pg_locks where not granted")
				.query(Integer.class)
				.single();
		}
		while (blocked < expected);
	}

	private static Throwable failureOf(Future<?> person) throws InterruptedException {
		try {
			person.get();
			return null;
		}
		catch (ExecutionException e) {
			return e.getCause();
		}
	}

	/** Locks the policy first, as every change in the app does. The second one then replaces the first one's version. */
	private Object correct(DateCorrection correction, LocalDate newDate) {
		return transaction.execute(status -> {
			jdbc.sql("select id from policies where id = ? for no key update").param(policy.id).query(Long.class).single();
			long version = policy.version(addOn, newDate);
			ledger.correctDate(policy.id, version, policy.event("DATE_CORRECTED"), correction, TODAY);
			return null;
		});
	}

	private void insertReversal() {
		jdbc.sql("""
				insert into ledger_entries (policy_id, coverage_version_id, event_id, type, amount, reverses_id,
					calculation, recorded_on, recorded_at)
				select policy_id, coverage_version_id, event_id, 'REVERSAL', -amount, id, calculation, recorded_on,
					now()
				from ledger_entries where id = ?
				""").param(charge.id()).update();
	}

}
