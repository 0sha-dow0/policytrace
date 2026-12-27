package com.policytrace.policy;

import java.time.LocalDate;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.policytrace.BusinessClock;
import com.policytrace.auth.AppUser;
import com.policytrace.signing.Document;
import com.policytrace.signing.DocumentRepository;
import com.policytrace.signing.DocumentType;
import com.policytrace.signing.Signature;
import com.policytrace.signing.SignatureRepository;
import com.policytrace.web.IdempotencyKeys;
import com.policytrace.web.RequestKey;

/** Creates a policy that waits for its signature. Nothing is charged yet. */
@Service
class PolicyIssuer {

	private final Quotes quotes;

	private final PolicyRepository policies;

	private final CoverageRepository coverages;

	private final CoverageVersionRepository versions;

	private final PolicyEvents events;

	private final DocumentRepository documents;

	private final SignatureRepository signatures;

	private final PolicyViews views;

	private final IdempotencyKeys keys;

	private final BusinessClock clock;

	PolicyIssuer(Quotes quotes, PolicyRepository policies, CoverageRepository coverages,
			CoverageVersionRepository versions, PolicyEvents events, DocumentRepository documents,
			SignatureRepository signatures, PolicyViews views, IdempotencyKeys keys, BusinessClock clock) {
		this.quotes = quotes;
		this.policies = policies;
		this.coverages = coverages;
		this.versions = versions;
		this.events = events;
		this.documents = documents;
		this.signatures = signatures;
		this.views = views;
		this.keys = keys;
		this.clock = clock;
	}

	PolicyPage issue(AppUser broker, NewPolicy request, RequestKey key) {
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
			Document document = documents.save(new Document(policy.getId(), event, DocumentType.POLICY,
					policy.title(), PolicyDocument.html(policy.getNumber(), quote)));
			signatures.save(new Signature(document.getId()));
			return views.page(policy);
		});
	}

}
