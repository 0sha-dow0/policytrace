package com.policytrace.integrationlog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

import com.policytrace.IntegrationTest;

@IntegrationTest
class IntegrationEventsTest {

	@Autowired
	IntegrationEvents log;

	@Autowired
	TransactionTemplate transaction;

	@Autowired
	JdbcClient jdbc;

	final String id = "evt_" + UUID.randomUUID();

	@Test
	void whatWeSentStaysEvenWhenTheRestIsRolledBack() {
		transaction.executeWithoutResult(status -> {
			log.sent(IntegrationLog.STRIPE, "open", id, true, "Page opened");
			log.sent(IntegrationLog.STRIPE, "open", id, false, "No answer");
			status.setRollbackOnly();
		});

		assertThat(rows()).containsExactly("service:stripe OUT open OK Page opened",
				"service:stripe OUT open FAILED No answer");
	}

	@Test
	void aMessageCountsOnlyTheFirstTime() {
		assertThat(receive(IntegrationLog.STRIPE)).isTrue();
		assertThat(receive(IntegrationLog.STRIPE)).isFalse();
		assertThat(receive(IntegrationLog.DOCUSIGN)).as("the same id of another service").isTrue();

		assertThat(rows()).containsExactly("service:stripe IN paid OK Payment 1",
				"service:docusign IN paid OK Payment 1");
	}

	/** Otherwise the message would be used up although nothing was saved for it. */
	@Test
	void aMessageIsForgottenWhenItsChangeIsRolledBack() {
		transaction.executeWithoutResult(status -> {
			assertThat(log.received(IntegrationLog.STRIPE, "paid", id, "Payment 1")).isTrue();
			status.setRollbackOnly();
		});

		assertThat(receive(IntegrationLog.STRIPE)).isTrue();
	}

	@Test
	void aMessageCannotBeSavedWithoutAChange() {
		assertThatThrownBy(() -> log.received(IntegrationLog.STRIPE, "paid", id, "Payment 1"))
			.isInstanceOf(IllegalTransactionStateException.class);
	}

	@Test
	void theLogIsReadInPagesOfFifty() {
		for (int i = 1; i <= 101; i++) {
			log.sent(IntegrationLog.DOCUSIGN, "check", id, i % 2 == 0, "Number " + i);
		}

		IntegrationEvents.Page newest = log.page(Long.MAX_VALUE);
		IntegrationEvents.Page older = log.page(newest.next());

		assertThat(newest.events()).hasSize(50);
		assertThat(newest.events().getFirst()).satisfies(event -> {
			assertThat(event.service() + " " + event.direction() + " " + event.action() + " " + event.externalId() + " "
					+ event.result() + " " + event.summary())
				.isEqualTo("service:docusign OUT check " + id + " FAILED Number 101");
			assertThat(event.createdAt()).isNotNull();
		});
		assertThat(newest.events().getLast().summary()).isEqualTo("Number 52");
		assertThat(older.events().getFirst().summary()).isEqualTo("Number 51");
		assertThat(older.events().getLast().summary()).isEqualTo("Number 2");
		long first = jdbc.sql("select min(id) from integration_events").query(Long.class).single();
		assertThat(log.page(first + 50).next()).as("exactly one full page left").isNull();
		assertThat(log.page(first).events()).isEmpty();
	}

	private boolean receive(String service) {
		return transaction.execute(status -> log.received(service, "paid", id, "Payment 1"));
	}

	private List<String> rows() {
		return jdbc.sql("""
				select concat_ws(' ', service, direction, action, result, summary) from integration_events
				where external_id = ? order by id
				""").param(id).query(String.class).list();
	}

}
