package com.policytrace.policy;

import java.time.LocalDate;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.policytrace.BusinessClock;
import com.policytrace.auth.AppUser;
import com.policytrace.web.IdempotencyKeys;
import com.policytrace.web.RequestKey;

/** Creates a policy that waits for its signature. Nothing is charged yet. */
@Service
public class PolicyIssuer {

	private final Quotes quotes;

	private final PolicyRepository policies;

	private final CoverageRepository coverages;

	private final CoverageVersionRepository versions;

	private final PolicyEvents events;

	private final PolicyDocuments documents;

	private final PolicyViews views;

	private final IdempotencyKeys keys;

	private final BusinessClock clock;

	PolicyIssuer(Quotes quotes, PolicyRepository policies, CoverageRepository coverages,
			CoverageVersionRepository versions, PolicyEvents events, PolicyDocuments documents, PolicyViews views,
			IdempotencyKeys keys, BusinessClock clock) {
		this.quotes = quotes;
		this.policies = policies;
		this.coverages = coverages;
		this.versions = versions;
		this.events = events;
		this.documents = documents;
		this.views = views;
		this.keys = keys;
		this.clock = clock;
	}

	public PolicyPage issue(AppUser broker, NewPolicy request, RequestKey key) {
		return keys.once(key, HttpStatus.CREATED, PolicyPage.class, () -> {
			Quote quote = quotes.price(request);
			LocalDate today = clock.today();
			Policy policy = policies
				.save(new Policy(policies.nextNumber(), quote.customer(), quote.term(), quote.limit(), quote.base()));
			for (Quote.PricedCoverage priced : quote.coverages()) {
				Coverage coverage = coverages
					.save(new Coverage(policy.getId(), priced.code(), priced.name(), priced.annualPrice()));
				versions.save(new CoverageVersion(coverage.getId(), quote.term().start(), today, clock.now(),
						broker.id()));
			}
			long event = events.byPerson(policy.getId(), EventType.ISSUED, broker.id(), null, Map.of());
			documents.policy(policy, event);
			return views.page(policy);
		});
	}

}
