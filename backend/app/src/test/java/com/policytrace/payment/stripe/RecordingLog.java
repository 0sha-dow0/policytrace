package com.policytrace.payment.stripe;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.policytrace.integrationlog.IntegrationLog;

/** Keeps what the gateways write to the log, so a test can read it. */
public final class RecordingLog implements IntegrationLog {

	private final List<Entry> entries = new CopyOnWriteArrayList<>();

	public List<Entry> entries() {
		return entries;
	}

	public Entry last() {
		return entries.getLast();
	}

	@Override
	public void sent(String service, String action, String externalId, boolean ok, String summary) {
		entries.add(new Entry(service, action, externalId, ok, summary));
	}

	@Override
	public boolean received(String service, String action, String messageId, String summary) {
		throw new UnsupportedOperationException("A gateway never saves a message.");
	}

	public record Entry(String service, String action, String externalId, boolean ok, String summary) {
	}

}
