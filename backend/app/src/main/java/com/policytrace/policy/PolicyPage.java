package com.policytrace.policy;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import com.policytrace.ledger.EntryType;
import com.policytrace.payment.PaymentStatus;
import com.policytrace.signing.DocumentType;
import com.policytrace.signing.SignatureStatus;
import com.policytrace.signing.SigningMethod;

/**
 * Everything on the page of one policy. The names are the contract with the frontend.
 *
 * @param annualTotal the yearly prices of all coverages that are not withdrawn
 */
public record PolicyPage(long id, String number, long version, PolicyStatus status, CustomerPart customer,
		LocalDate startDate, LocalDate endDate, int termDays, BigDecimal limitAmount, String basePriceFormula,
		BigDecimal annualTotal, List<CoveragePart> coverages, AccountPart account, List<LinePart> openLines,
		List<DocumentPart> documents, List<PaymentPart> payments) {

	public record CustomerPart(long id, String businessName, String contactEmail) {
	}

	public record CoveragePart(long id, String code, String name, BigDecimal annualPrice, CoverageStatus status,
			LocalDate effectiveDate) {
	}

	/** @param inProgress what a payment under way will settle */
	public record AccountPart(BigDecimal amountDue, BigDecimal credit, BigDecimal inProgress) {
	}

	public record LinePart(long id, EntryType type, String coverageName, BigDecimal amount, String formula,
			LocalDate recordedOn) {
	}

	/** @param signature null for a document that needs none */
	public record DocumentPart(long id, DocumentType type, String title, SignaturePart signature) {
	}

	public record SignaturePart(SignatureStatus status, SigningMethod method, Instant signedAt) {
	}

	/** @param reason why it failed or was closed */
	public record PaymentPart(long id, BigDecimal amount, PaymentStatus status, Instant createdAt,
			Instant completedAt, String cardBrand, String cardLast4, String reason) {
	}

}
