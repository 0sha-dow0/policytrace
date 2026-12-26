package com.policytrace.payment.stripe;

import org.springframework.context.annotation.Fallback;
import org.springframework.stereotype.Component;

import com.policytrace.integrationlog.IntegrationLog;

/** Lets the app start in tests until the real log exists. Delete this file once it does. */
@Component
@Fallback
class StandInIntegrationLog implements IntegrationLog {

	@Override
	public void sent(String service, String action, String externalId, boolean ok, String summary) {
	}

	@Override
	public boolean received(String service, String action, String messageId, String summary) {
		return true;
	}

}
