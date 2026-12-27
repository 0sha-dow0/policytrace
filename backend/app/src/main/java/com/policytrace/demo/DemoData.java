package com.policytrace.demo;

import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.policytrace.BusinessClock;
import com.policytrace.auth.AppUser;
import com.policytrace.auth.DeletedLogins;
import com.policytrace.auth.Role;
import com.policytrace.customer.CustomerService;
import com.policytrace.demo.DemoMoney.Moved;
import com.policytrace.payment.OneAtATime;
import com.policytrace.web.ApiException;

/**
 * Replaces everything in the database with the demo stories. First Stripe moves all the money, without a transaction.
 * Then one transaction removes the old data and saves the new, so a failure anywhere changes nothing.
 */
@Service
@ConditionalOnProperty(name = "app.demo.enabled", havingValue = "true")
class DemoData {

	private static final Logger log = LoggerFactory.getLogger(DemoData.class);

	/** Everything about policies. Logins, customers and the integration log are only partly removed. */
	private static final String POLICY_TABLES = "policies, coverages, coverage_versions, policy_events, ledger_entries, "
			+ "payments, payment_lines, refunds, refund_lines, refund_parts, documents, signatures, idempotency_keys";

	private static final Duration LONGEST_WAIT = Duration.ofSeconds(20);

	private final ReentrantLock running = new ReentrantLock();

	private final DemoMoney stripe;

	private final DemoBuilder builder;

	private final CustomerService customers;

	private final OneAtATime oneAtATime;

	private final DeletedLogins deletedLogins;

	private final JdbcClient jdbc;

	private final TransactionTemplate transaction;

	private final BusinessClock clock;

	DemoData(DemoMoney stripe, DemoBuilder builder, CustomerService customers, OneAtATime oneAtATime,
			DeletedLogins deletedLogins, JdbcClient jdbc, TransactionTemplate transaction, BusinessClock clock) {
		this.stripe = stripe;
		this.builder = builder;
		this.customers = customers;
		this.oneAtATime = oneAtATime;
		this.deletedLogins = deletedLogins;
		this.jdbc = jdbc;
		this.transaction = transaction;
		this.clock = clock;
	}

	/** @throws com.policytrace.integrationlog.ServiceUnavailableException when Stripe failed. Nothing has changed */
	void reset() {
		load(false);
	}

	/** For the first start. Does nothing once there is a policy, also when it was issued a moment ago. */
	void loadIfEmpty() {
		load(true);
	}

	private void load(boolean onlyIfEmpty) {
		if (!running.tryLock()) {
			throw ApiException.notPossibleNow("The demo data is being loaded right now. Please wait a moment.");
		}
		try {
			if (onlyIfEmpty && hasPolicies()) {
				return;
			}
			// What Stripe does from here on stays in the log, because it belongs to the new data.
			long lastLogEntry = highestId("integration_events");
			List<Moved> money = stripe.move(DemoStory.all(clock.today()));
			String passwordHash = customers.hashDemoPassword();
			oneAtATime.runAlone(() -> whenNoTableIsInUse(() -> {
				if (onlyIfEmpty && hasPolicies()) {
					return Optional.empty();
				}
				long lastLogin = removeEverything(lastLogEntry);
				AppUser broker = broker();
				money.forEach(each -> builder.build(broker, passwordHash, each));
				return Optional.of(lastLogin);
			}).ifPresent(lastLogin -> {
				deletedLogins.upTo(lastLogin);
				log.info("Demo data loaded");
			}));
		}
		finally {
			running.unlock();
		}
	}

	/**
	 * Takes all tables at once or none. Waiting for one while holding another could block a request that needs them the
	 * other way round. No request keeps a table for long, because none asks Stripe or DocuSign inside a transaction.
	 */
	private Optional<Long> whenNoTableIsInUse(Supplier<Optional<Long>> work) {
		Instant giveUp = Instant.now().plus(LONGEST_WAIT);
		while (true) {
			try {
				return transaction.execute(status -> {
					jdbc.sql("lock table " + POLICY_TABLES + ", customers, users in access exclusive mode nowait").update();
					return work.get();
				});
			}
			catch (DataAccessException e) {
				if (!isTableInUse(e) || Instant.now().isAfter(giveUp)) {
					throw e;
				}
				pause();
			}
		}
	}

	/** Spring has no exception of its own for this answer of Postgres. */
	private static boolean isTableInUse(DataAccessException e) {
		return e.getMostSpecificCause() instanceof SQLException refused && "55P03".equals(refused.getSQLState());
	}

	/**
	 * Ids go on from where they were, so a late message from Stripe never matches a new payment.
	 *
	 * @return the highest id of a login so far
	 */
	private long removeEverything(long lastLogEntry) {
		long lastLogin = highestId("users");
		// The ledger refuses TRUNCATE without this. It ends with the transaction.
		jdbc.sql("set local policytrace.demo_reset = 'on'").update();
		jdbc.sql("truncate " + POLICY_TABLES).update();
		jdbc.sql("delete from users where role = 'POLICYHOLDER'").update();
		jdbc.sql("delete from customers").update();
		jdbc.sql("delete from integration_events where id <= ?").param(lastLogEntry).update();
		return lastLogin;
	}

	private AppUser broker() {
		return jdbc.sql("select id from users where email = ?")
			.param(DemoUsersSeeder.BROKER_EMAIL)
			.query((rs, row) -> new AppUser(rs.getLong("id"), DemoUsersSeeder.BROKER_EMAIL, Role.BROKER, null))
			.single();
	}

	private boolean hasPolicies() {
		return jdbc.sql("select exists (select 1 from policies)").query(Boolean.class).single();
	}

	private long highestId(String table) {
		return jdbc.sql("select coalesce(max(id), 0) from " + table).query(Long.class).single();
	}

	private static void pause() {
		try {
			Thread.sleep(50);
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Stopped while waiting for the database", e);
		}
	}

}
