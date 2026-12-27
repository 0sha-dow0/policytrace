package com.policytrace.signing;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.swagger.v3.oas.annotations.media.Schema;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.policytrace.AppProperties;
import com.policytrace.BusinessClock;
import com.policytrace.auth.AppUser;
import com.policytrace.auth.UserAccountRepository;
import com.policytrace.integrationlog.IntegrationLog;
import com.policytrace.integrationlog.ServiceUnavailableException;
import com.policytrace.policy.EventType;
import com.policytrace.policy.Policies;
import com.policytrace.policy.Policy;
import com.policytrace.policy.PolicyEvents;
import com.policytrace.policy.PolicyPage;
import com.policytrace.policy.PolicyStatus;
import com.policytrace.policy.PolicyViews;
import com.policytrace.policy.PolicyCharges;
import com.policytrace.signing.SigningGateway.Signer;
import com.policytrace.signing.SigningGateway.State;
import com.policytrace.web.ApiException;
import com.policytrace.web.IdempotencyKeys;
import com.policytrace.web.RequestKey;

/**
 * Signing at DocuSign or on paper. No transaction is open while DocuSign is asked. Each step saves only what is
 * still true after taking the lock, so two people, or a late answer, cannot sign twice.
 */
@Service
public class SigningService {

	/** @param url where to sign, or null when there is nothing left to sign */
	@Schema(name = "SigningLink")
	record Link(SignatureStatus status, String url) {
	}

	record Result(SignatureStatus status, long policyId, PolicyStatus policyStatus) {
	}

	/** What is needed to talk to DocuSign, read before the call. */
	private record Request(long policyId, SignatureStatus status, String envelopeId, String title, String content,
			Signer signer) {
	}

	private static final Logger log = LoggerFactory.getLogger(SigningService.class);

	private final SigningGateway gateway;

	private final Policies policies;

	private final PolicyViews views;

	private final PolicyEvents events;

	private final PolicyCharges charges;

	private final DocumentRepository documents;

	private final SignatureRepository signatures;

	private final UserAccountRepository users;

	private final IdempotencyKeys keys;

	private final TransactionTemplate transaction;

	private final BusinessClock clock;

	private final String appUrl;

	SigningService(SigningGateway gateway, Policies policies, PolicyViews views, PolicyEvents events,
			PolicyCharges charges, DocumentRepository documents, SignatureRepository signatures,
			UserAccountRepository users, IdempotencyKeys keys, TransactionTemplate transaction, BusinessClock clock,
			AppProperties props) {
		this.gateway = gateway;
		this.policies = policies;
		this.views = views;
		this.events = events;
		this.charges = charges;
		this.documents = documents;
		this.signatures = signatures;
		this.users = users;
		this.keys = keys;
		this.transaction = transaction;
		this.clock = clock;
		this.appUrl = props.url();
	}

	/** Gives the customer a link to sign at DocuSign, unless they have already signed. */
	Link start(AppUser user, long documentId) {
		Request request = read(user, documentId);
		SignatureStatus status = request.status();
		if (status == SignatureStatus.PENDING && request.envelopeId() != null) {
			// Maybe the customer signed last time and closed the tab before coming back to us.
			State state = gateway.check(request.envelopeId());
			if (state.status() == State.Status.WAITING) {
				return link(request, documentId, request.envelopeId());
			}
			save(request.policyId(), documentId, request.envelopeId(), state);
			status = read(user, documentId).status();
		}
		if (status == SignatureStatus.SIGNED) {
			return new Link(status, null);
		}
		if (status == SignatureStatus.CLOSED) {
			throw ApiException.notPossibleNow(whyNot(status));
		}
		return link(request, documentId, send(request, documentId));
	}

	private Link link(Request request, long documentId, String envelope) {
		return new Link(SignatureStatus.PENDING,
				gateway.signingUrl(envelope, request.signer(), appUrl + "/documents/" + documentId + "/signed"));
	}

	/** Sends a new envelope. When two clicks do this at the same moment, both use the one that was saved first. */
	private String send(Request request, long documentId) {
		String sent = gateway.send(request.title(), request.content(), request.signer());
		String current = transaction.execute(status -> {
			policies.lock(request.policyId());
			Signature signature = signature(documentId);
			if (signature.isOpen() && Objects.equals(signature.getEnvelopeId(), request.envelopeId())) {
				signature.sent(sent);
			}
			return signature.getStatus() == SignatureStatus.PENDING ? signature.getEnvelopeId() : null;
		});
		if (!sent.equals(current)) {
			cancelEnvelope(sent, "Not needed");
		}
		if (current == null) {
			throw ApiException.notPossibleNow("This document changed a moment ago. Please reload.");
		}
		return current;
	}

	/** Asks DocuSign whether the customer has signed. Nothing else counts as signed, except paper. */
	Result refresh(AppUser user, long documentId) {
		Request request = read(user, documentId);
		if (request.status() == SignatureStatus.PENDING && request.envelopeId() != null) {
			State state = gateway.check(request.envelopeId());
			save(request.policyId(), documentId, request.envelopeId(), state);
		}
		return transaction.execute(status -> {
			Policy policy = policies.visible(user, request.policyId());
			return new Result(signature(documentId).getStatus(), policy.getId(), policy.statusOn(clock.today()));
		});
	}

	/** Simulated. For when DocuSign does not work, recorded by the broker with a reason. */
	PolicyPage signedOnPaper(AppUser broker, long documentId, long version, String reason, RequestKey key) {
		return keys.once(key, HttpStatus.OK, PolicyPage.class, () -> {
			Policy policy = policies.lock(broker, policyId(documentId));
			Signature signature = signature(documentId);
			policy.checkVersion(version);
			if (!signature.isOpen()) {
				throw ApiException.notPossibleNow(whyNot(signature.getStatus()));
			}
			long event = events.byPerson(policy.getId(), EventType.SIGNED_ON_PAPER, broker.id(), reason, Map.of());
			signed(policy, documentId, SigningMethod.PAPER, clock.now(), event);
			return views.page(policy);
		});
	}

	/** Simulated, for demo data. Shown as "Signed (demo)". */
	@Transactional(propagation = Propagation.MANDATORY)
	public void signedForDemo(AppUser customer, long documentId) {
		Policy policy = policies.lock(customer, policyId(documentId));
		long event = events.byPerson(policy.getId(), EventType.SIGNED, customer.id(), null,
				Map.of("method", SigningMethod.DEMO));
		signed(policy, documentId, SigningMethod.DEMO, clock.shownTime(), event);
	}

	/**
	 * Part of withdrawing a policy, or of replacing its documents.
	 *
	 * @return the envelopes the customer could still sign, to cancel afterwards
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public List<String> closeSignatures(long policyId) {
		return close(signatures.ofPolicy(policyId));
	}

	/** The same for one added coverage. */
	@Transactional(propagation = Propagation.MANDATORY)
	public List<String> closeSignaturesOfCoverage(long coverageId) {
		return close(signatures.ofCoverage(coverageId));
	}

	private static List<String> close(List<Signature> all) {
		List<String> waiting = all.stream()
			.filter(signature -> signature.getStatus() == SignatureStatus.PENDING)
			.map(Signature::getEnvelopeId)
			.filter(Objects::nonNull)
			.toList();
		all.forEach(Signature::closeUnlessSigned);
		return waiting;
	}

	/** Tidying up at DocuSign. Nothing on our side depends on it, so a failure is only logged. */
	public void cancelEnvelope(String envelopeId, String reason) {
		try {
			gateway.cancel(envelopeId, reason);
		}
		catch (ServiceUnavailableException e) {
			log.warn("DocuSign did not cancel envelope {}", envelopeId, e);
		}
	}

	private void save(long policyId, long documentId, String envelope, State state) {
		transaction.executeWithoutResult(status -> {
			Policy policy = policies.lock(policyId);
			Signature signature = signature(documentId);
			// Signed, closed or sent again in the meantime.
			if (!signature.isWaitingFor(envelope)) {
				return;
			}
			long signer = users.findFirstByCustomerIdOrderById(policy.getCustomer().getId()).orElseThrow().getId();
			if (state.status() == State.Status.SIGNED) {
				long event = events.byPerson(policyId, EventType.SIGNED, signer, null, Map.of("service",
						IntegrationLog.DOCUSIGN, "envelope", envelope, "signedAt", state.signedAt().toString()));
				signed(policy, documentId, SigningMethod.DOCUSIGN, state.signedAt(), event);
			}
			else if (state.status() == State.Status.DECLINED) {
				events.byPerson(policyId, EventType.SIGNATURE_DECLINED, signer, null,
						Map.of("service", IntegrationLog.DOCUSIGN, "envelope", envelope));
				signature.declined();
			}
		});
	}

	/** The same for DocuSign and paper: what the document is about is confirmed, charged, and can be paid. */
	private void signed(Policy policy, long documentId, SigningMethod method, Instant when, long event) {
		signature(documentId).signed(method, when);
		Long added = documents.findById(documentId).orElseThrow().getCoverageId();
		if (added != null) {
			charges.confirmAndChargeAdded(policy, added, event);
			return;
		}
		policy.signed();
		charges.confirmAndCharge(policy, event);
	}

	private Request read(AppUser user, long documentId) {
		return transaction.execute(status -> {
			Policy policy = policies.visible(user, policyId(documentId));
			Document document = documents.findById(documentId).orElseThrow();
			Signature signature = signature(documentId);
			return new Request(policy.getId(), signature.getStatus(), signature.getEnvelopeId(), document.getTitle(),
					document.getContent(),
					new Signer(policy.getCustomer().getBusinessName(), policy.getCustomer().getContactEmail()));
		});
	}

	private long policyId(long documentId) {
		return documents.findById(documentId).orElseThrow(ApiException::notFound).getPolicyId();
	}

	private Signature signature(long documentId) {
		return signatures.findByDocumentId(documentId)
			.orElseThrow(() -> ApiException.notPossibleNow("This document needs no signature."));
	}

	private static String whyNot(SignatureStatus status) {
		return status == SignatureStatus.SIGNED ? "This document is already signed."
				: "This document needs no signature any more, because it was withdrawn or replaced.";
	}

}
