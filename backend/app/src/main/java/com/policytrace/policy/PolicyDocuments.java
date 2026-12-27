package com.policytrace.policy;

import java.util.List;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.policytrace.policy.CoverageRepository.WithVersion;
import com.policytrace.signing.Document;
import com.policytrace.signing.DocumentRepository;
import com.policytrace.signing.DocumentRepository.WithSignature;
import com.policytrace.signing.DocumentType;
import com.policytrace.signing.Signature;
import com.policytrace.signing.SignatureRepository;
import com.policytrace.signing.SigningService;

/** Makes the document for each change, and the signature it needs. */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class PolicyDocuments {

	private final CoverageRepository coverages;

	private final DocumentRepository documents;

	private final SignatureRepository signatures;

	private final SigningService signing;

	PolicyDocuments(CoverageRepository coverages, DocumentRepository documents, SignatureRepository signatures,
			SigningService signing) {
		this.coverages = coverages;
		this.documents = documents;
		this.signatures = signatures;
		this.signing = signing;
	}

	/** Everything the policy starts with. The customer signs once for all of it. */
	void policy(Policy policy, long event) {
		List<Coverage> all = coverages.findByPolicyIdOrderById(policy.getId());
		toSign(new Document(policy.getId(), event, DocumentType.POLICY, policy.title(),
				PolicyDocument.policy(policy, all)));
	}

	void endorsement(Policy policy, WithVersion added, long event) {
		Coverage coverage = added.coverage();
		toSign(new Document(policy.getId(), coverage.getId(), event, DocumentType.ENDORSEMENT,
				"Added coverage: " + coverage.getName() + ", policy " + policy.getNumber(),
				PolicyDocument.endorsement(policy, coverage, added.version().getEffectiveDate(),
						PolicyCharges.fullCharge(policy, added))));
	}

	void correction(Policy policy, Correction correction, String reason, long event) {
		documents.save(new Document(policy.getId(), correction.coverage().getId(), event, DocumentType.CORRECTION,
				"Correction: " + correction.coverage().getName() + ", policy " + policy.getNumber(),
				PolicyDocument.correction(policy, correction, reason)));
	}

	/** @param content about the money, made by the cancellation package. Needs no signature */
	public void cancellation(Policy policy, String content, long event) {
		documents.save(new Document(policy.getId(), event, DocumentType.CANCELLATION,
				"Cancellation of policy " + policy.getNumber(), content));
	}

	/**
	 * Replaces every document that still waits for its signature, because the name on it was wrong.
	 *
	 * @return the envelopes the customer could still sign, to cancel afterwards
	 */
	public List<String> replaceUnsigned(Policy policy, long event) {
		List<Document> waiting = documents.ofPolicy(policy.getId())
			.stream()
			.filter(each -> each.signature() != null && each.signature().isOpen())
			.map(WithSignature::document)
			.toList();
		List<String> envelopes = signing.closeSignatures(policy.getId());
		for (Document old : waiting) {
			if (old.getCoverageId() == null) {
				policy(policy, event);
			}
			else {
				endorsement(policy, coverages.current(policy.getId())
					.stream()
					.filter(each -> each.coverage().getId().equals(old.getCoverageId()))
					.findFirst()
					.orElseThrow(), event);
			}
		}
		return envelopes;
	}

	private void toSign(Document document) {
		signatures.save(new Signature(documents.save(document).getId()));
	}

}
