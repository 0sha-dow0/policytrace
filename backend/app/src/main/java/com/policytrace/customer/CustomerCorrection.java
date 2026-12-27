package com.policytrace.customer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.policytrace.auth.AppUser;
import com.policytrace.auth.UserAccountRepository;
import com.policytrace.customer.CustomerController.CustomerView;
import com.policytrace.policy.EventType;
import com.policytrace.policy.Policies;
import com.policytrace.policy.Policy;
import com.policytrace.policy.PolicyDocuments;
import com.policytrace.policy.PolicyEvents;
import com.policytrace.signing.SigningService;
import com.policytrace.web.ApiException;
import com.policytrace.web.IdempotencyKeys;
import com.policytrace.web.RequestKey;

/** Corrects the name or the email of a customer. No money changes, and signed documents keep the old name. */
@Service
class CustomerCorrection {

	private final CustomerRepository customers;

	private final UserAccountRepository users;

	private final Policies policies;

	private final PolicyEvents events;

	private final PolicyDocuments documents;

	private final SigningService signing;

	private final IdempotencyKeys keys;

	CustomerCorrection(CustomerRepository customers, UserAccountRepository users, Policies policies,
			PolicyEvents events, PolicyDocuments documents, SigningService signing, IdempotencyKeys keys) {
		this.customers = customers;
		this.users = users;
		this.policies = policies;
		this.events = events;
		this.documents = documents;
		this.signing = signing;
		this.keys = keys;
	}

	CustomerView correct(AppUser broker, long customerId, String name, String email, String reason, RequestKey key) {
		List<String> envelopes = new ArrayList<>();
		CustomerView answer;
		try {
			answer = keys.once(key, HttpStatus.OK, CustomerView.class, () -> {
				// The locks come first, so the customer is read after any other change that is still being saved.
				List<Policy> all = policies.lockAllOf(customerId);
				Customer customer = customers.findById(customerId).orElseThrow(ApiException::notFound);
				Map<String, Object> details = changes(customer, name, email);
				if (!email.equals(customer.getContactEmail()) && users.findByEmail(email).isPresent()) {
					throw CustomerService.emailTaken();
				}
				customer.correct(name, email);
				// The email is also the login.
				users.findFirstByCustomerIdOrderById(customerId).orElseThrow().setEmail(email);
				for (Policy policy : all) {
					long version = policy.getVersion();
					long event = events.byPerson(policy.getId(), EventType.CUSTOMER_CORRECTED, broker.id(), reason,
							details);
					envelopes.addAll(documents.replaceUnsigned(policy, event));
					policies.newVersion(policy, version);
				}
				policies.flush();
				return CustomerView.of(customer);
			});
		}
		catch (DataIntegrityViolationException e) {
			// Someone else used the email in the meantime.
			if (users.findByEmail(email).isPresent()) {
				throw CustomerService.emailTaken();
			}
			throw e;
		}
		// Only tidying up. DocuSign needs name and email to match, so a new envelope is sent when the customer signs.
		envelopes.forEach(envelope -> signing.cancelEnvelope(envelope, reason));
		return answer;
	}

	/** Only what was wrong, with the old and the new value. */
	private static Map<String, Object> changes(Customer customer, String name, String email) {
		Map<String, Object> changes = new LinkedHashMap<>();
		if (!name.equals(customer.getBusinessName())) {
			changes.put("businessName", Map.of("old", customer.getBusinessName(), "new", name));
		}
		if (!email.equals(customer.getContactEmail())) {
			changes.put("contactEmail", Map.of("old", customer.getContactEmail(), "new", email));
		}
		if (changes.isEmpty()) {
			throw ApiException.invalid("businessName", "Change the name or the email.");
		}
		return changes;
	}

}
