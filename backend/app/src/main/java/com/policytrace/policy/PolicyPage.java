package com.policytrace.policy;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import com.policytrace.ledger.EntryType;
import com.policytrace.payment.PaymentStatus;
import com.policytrace.pricing.BusinessType;
import com.policytrace.pricing.CoverageLimit;
import com.policytrace.refund.RefundViews;
import com.policytrace.signing.DocumentType;
import com.policytrace.signing.SignatureStatus;
import com.policytrace.signing.SigningMethod;

/**
 * Everything on the page of one policy. The names are the contract with the frontend.
 *
 * @param pricedWith what the main price is calculated from, as saved on this policy
 * @param annualTotal the yearly prices of all coverages that are not withdrawn
 * @param refunds newest first
 * @param cancellation null when the policy is not cancelled
 * @param corrections of dates and prices, newest first
 */
public record PolicyPage(long id, String number, long version, PolicyStatus status, CustomerPart customer,
		LocalDate startDate, LocalDate endDate, int termDays, BigDecimal limitAmount, String basePriceFormula,
		PricedWith pricedWith, BigDecimal annualTotal, List<CoveragePart> coverages, AccountPart account, List<LinePart> openLines,
		List<DocumentPart> documents, List<PaymentPart> payments, List<RefundViews.View> refunds,
		RefundViews.CancellationPart cancellation,
		List<PolicyEvents.Corrected> corrections) {

	public record CustomerPart(long id, String businessName, String contactEmail) {
	}

	/** Never from the customer, whose values can be from a later policy. A correction starts with these. */
	public record PricedWith(BigDecimal annualSales, BusinessType businessType, CoverageLimit limit) {
	}

	/** @param documentId the document of this coverage that waits for its signature, or null */
	public record CoveragePart(long id, String code, String name, BigDecimal annualPrice, CoverageStatus status,
			LocalDate effectiveDate, boolean canCorrectDate, Long documentId) {
	}

	/**
	 * @param inProgress what a payment or a refund under way will settle. Below zero for a refund
	 * @param tooSmallToPay true when the amount due is less than a card payment can be
	 */
	public record AccountPart(BigDecimal amountDue, BigDecimal credit, BigDecimal inProgress,
			boolean tooSmallToPay) {
	}

	public record LinePart(long id, EntryType type, String coverageName, BigDecimal amount, String formula,
			LocalDate recordedOn) {
	}

	/**
	 * @param signature null for a document that needs none
	 * @param coverageName null for a document about the whole policy
	 */
	public record DocumentPart(long id, DocumentType type, String title, SignaturePart signature,
			String coverageName) {
	}

	public record SignaturePart(SignatureStatus status, SigningMethod method, Instant signedAt) {
	}

	/**
	 * @param reason why it failed or was closed
	 * @param demo loaded as demo data, so Stripe shows another date
	 */
	public record PaymentPart(long id, BigDecimal amount, PaymentStatus status, Instant createdAt,
			Instant completedAt, String cardBrand, String cardLast4, String reason, boolean demo) {
	}

}
