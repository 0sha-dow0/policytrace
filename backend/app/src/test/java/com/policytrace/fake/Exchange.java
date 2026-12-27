package com.policytrace.fake;

import java.util.function.Consumer;

import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.policytrace.integrationlog.IntegrationLog;
import com.policytrace.integrationlog.ServiceUnavailableException;

/**
 * What both fakes do around each call: refuse one made while a database transaction is open, be down when a test
 * says so, and write the integration log like the real gateways.
 */
class Exchange {

	private final String service;

	private final IntegrationLog log;

	private volatile boolean down;

	private volatile Consumer<String> beforeAnswer = action -> {
	};

	Exchange(String service, IntegrationLog log) {
		this.service = service;
		this.log = log;
	}

	void setDown(boolean down) {
		this.down = down;
	}

	/** Runs after the service did its work and before we get the answer. It may wait, or throw. */
	void beforeAnswer(Consumer<String> hook) {
		this.beforeAnswer = hook;
	}

	void reset() {
		down = false;
		beforeAnswer = action -> {
		};
	}

	void start(String action) {
		if (TransactionSynchronizationManager.isActualTransactionActive()) {
			throw new IllegalStateException("A database transaction is open while asking " + service + " to " + action);
		}
		if (down) {
			throw refuse(action, null, "No answer");
		}
	}

	void answer(String action, String externalId, String summary) {
		beforeAnswer.accept(action);
		log.sent(service, action, externalId, true, summary);
	}

	/** For a call that the app logs itself. */
	void answerWithoutLog(String action) {
		beforeAnswer.accept(action);
	}

	ServiceUnavailableException refuse(String action, String externalId, String summary) {
		log.sent(service, action, externalId, false, summary);
		return new ServiceUnavailableException(service, summary, null);
	}

}
