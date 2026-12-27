package com.policytrace.signing;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** What was put in front of the customer. The content never changes, so it is always what they signed. */
@Entity
@Table(name = "documents")
public class Document {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false)
	private Long policyId;

	@Column(nullable = false)
	private Long eventId;

	/** The one coverage it is about. Empty for a document about the whole policy. */
	private Long coverageId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private DocumentType type;

	@Column(nullable = false)
	private String title;

	@Column(nullable = false)
	private String content;

	protected Document() {
	}

	/** @param content one page of HTML, with every name escaped */
	public Document(long policyId, long eventId, DocumentType type, String title, String content) {
		this(policyId, null, eventId, type, title, content);
	}

	/** @param coverageId when it is about one coverage, otherwise null */
	public Document(long policyId, Long coverageId, long eventId, DocumentType type, String title, String content) {
		this.policyId = policyId;
		this.coverageId = coverageId;
		this.eventId = eventId;
		this.type = type;
		this.title = title;
		this.content = content;
	}

	public Long getId() {
		return id;
	}

	public Long getPolicyId() {
		return policyId;
	}

	public Long getCoverageId() {
		return coverageId;
	}

	public DocumentType getType() {
		return type;
	}

	public String getTitle() {
		return title;
	}

	public String getContent() {
		return content;
	}

}
