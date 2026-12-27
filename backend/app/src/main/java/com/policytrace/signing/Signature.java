package com.policytrace.signing;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** The signature a document needs. Only documents that need one have it. */
@Entity
@Table(name = "signatures")
public class Signature {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, unique = true)
	private Long documentId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private SignatureStatus status;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private SigningMethod method;

	/** DocuSign's id. Empty until the customer starts signing. */
	@Column(unique = true)
	private String envelopeId;

	private Instant signedAt;

	protected Signature() {
	}

	public Signature(long documentId) {
		this.documentId = documentId;
		this.status = SignatureStatus.PENDING;
		this.method = SigningMethod.DOCUSIGN;
	}

	/** Also after the customer declined, because they can change their mind. */
	public boolean isOpen() {
		return status == SignatureStatus.PENDING || status == SignatureStatus.DECLINED;
	}

	/** True while the customer can sign this envelope at DocuSign. */
	boolean isWaitingFor(String envelope) {
		return status == SignatureStatus.PENDING && envelope.equals(envelopeId);
	}

	void sent(String envelope) {
		status = SignatureStatus.PENDING;
		envelopeId = envelope;
	}

	void signed(SigningMethod how, Instant when) {
		status = SignatureStatus.SIGNED;
		method = how;
		signedAt = when;
	}

	void declined() {
		status = SignatureStatus.DECLINED;
	}

	/** The document was withdrawn or replaced, so nobody has to sign it any more. A given signature stays. */
	void closeUnlessSigned() {
		if (status != SignatureStatus.SIGNED) {
			status = SignatureStatus.CLOSED;
		}
	}

	public SignatureStatus getStatus() {
		return status;
	}

	public SigningMethod getMethod() {
		return method;
	}

	public String getEnvelopeId() {
		return envelopeId;
	}

	public Instant getSignedAt() {
		return signedAt;
	}

}
