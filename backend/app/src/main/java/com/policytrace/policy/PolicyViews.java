package com.policytrace.policy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.policytrace.BusinessClock;
import com.policytrace.auth.AppUser;
import com.policytrace.customer.Customer;
import com.policytrace.ledger.Ledger;
import com.policytrace.ledger.LedgerEntry;
import com.policytrace.payment.Payment;
import com.policytrace.payment.PaymentRepository;
import com.policytrace.policy.CoverageRepository.WithVersion;
import com.policytrace.pricing.AccountSummary;
import com.policytrace.pricing.Total;
import com.policytrace.signing.Document;
import com.policytrace.signing.DocumentRepository;
import com.policytrace.signing.DocumentType;
import com.policytrace.signing.Signature;

/**
 * What people see of policies. Only reads. Each method sees the database as it was at one moment (repeatable
 * read), so a payment that arrives between two queries cannot be half on the page.
 */
@Component
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class PolicyViews {

	/** @param amountDue everything that is not paid yet, also while a payment page is open */
	record Row(long id, String number, PolicyStatus status, String customerName, LocalDate startDate,
			LocalDate endDate, BigDecimal amountDue, BigDecimal credit) {
	}

	/** @param content one page of HTML with all names escaped */
	record DocumentWithContent(long id, DocumentType type, String title, PolicyPage.SignaturePart signature,
			String content) {
	}

	private final Policies policies;

	private final PolicyRepository repository;

	private final CoverageRepository coverages;

	private final Ledger ledger;

	private final DocumentRepository documents;

	private final PaymentRepository payments;

	private final BusinessClock clock;

	PolicyViews(Policies policies, PolicyRepository repository, CoverageRepository coverages, Ledger ledger,
			DocumentRepository documents, PaymentRepository payments, BusinessClock clock) {
		this.policies = policies;
		this.repository = repository;
		this.coverages = coverages;
		this.ledger = ledger;
		this.documents = documents;
		this.payments = payments;
		this.clock = clock;
	}

	/** Two queries, however many policies there are. */
	List<Row> list(AppUser user) {
		List<Policy> found = user.isBroker() ? repository.findAllWithCustomer()
				: repository.findOfCustomer(user.customerId());
		Map<Long, AccountSummary> accounts = ledger.summaries(found.stream().map(Policy::getId).toList());
		LocalDate today = clock.today();
		return found.stream().map(policy -> {
			AccountSummary account = accounts.get(policy.getId());
			return new Row(policy.getId(), policy.getNumber(), policy.statusOn(today),
					policy.getCustomer().getBusinessName(), policy.getStartDate(), policy.getEndDate(),
					account.unpaid(), account.credit());
		}).toList();
	}

	PolicyPage page(AppUser user, long policyId) {
		return page(policies.visible(user, policyId));
	}

	/** Also the answer to a change, inside its transaction. The change must be flushed first. */
	public PolicyPage page(Policy policy) {
		long id = policy.getId();
		Map<Long, WithVersion> current = new LinkedHashMap<>();
		Map<Long, String> coverageNames = new HashMap<>();
		for (WithVersion each : coverages.versions(id)) {
			// The versions come in order, so the last one stays.
			current.put(each.coverage().getId(), each);
			coverageNames.put(each.version().getId(), each.coverage().getName());
		}
		AccountSummary account = ledger.summary(id);
		Customer customer = policy.getCustomer();
		return new PolicyPage(id, policy.getNumber(), policy.getVersion(), policy.statusOn(clock.today()),
				new PolicyPage.CustomerPart(customer.getId(), customer.getBusinessName(), customer.getContactEmail()),
				policy.getStartDate(), policy.getEndDate(), policy.term().days(), policy.getLimitAmount(),
				policy.basePremium().formula(), annualTotal(current.values()),
				current.values().stream().map(PolicyViews::coverage).toList(),
				new PolicyPage.AccountPart(account.amountDue(), account.credit(), account.inProgress()),
				ledger.openLines(id).stream().map(line -> line(line, coverageNames)).toList(),
				documents.ofPolicy(id).stream().map(PolicyViews::document).toList(),
				payments.findByPolicyIdOrderByIdDesc(id).stream().map(PolicyViews::payment).toList());
	}

	List<DocumentWithContent> documents(AppUser user, long policyId) {
		Policy policy = policies.visible(user, policyId);
		return documents.ofPolicy(policy.getId())
			.stream()
			.map(each -> new DocumentWithContent(each.document().getId(), each.document().getType(),
					each.document().getTitle(), signature(each.signature()), each.document().getContent()))
			.toList();
	}

	private static BigDecimal annualTotal(Collection<WithVersion> current) {
		return Total.of(current.stream()
			.map(WithVersion::coverage)
			.filter(coverage -> coverage.getStatus() != CoverageStatus.WITHDRAWN)
			.map(Coverage::getAnnualPrice)
			.toList());
	}

	private static PolicyPage.CoveragePart coverage(WithVersion each) {
		Coverage coverage = each.coverage();
		return new PolicyPage.CoveragePart(coverage.getId(), coverage.getCode(), coverage.getName(),
				coverage.getAnnualPrice(), coverage.getStatus(), each.version().getEffectiveDate());
	}

	private static PolicyPage.LinePart line(LedgerEntry entry, Map<Long, String> coverageNames) {
		return new PolicyPage.LinePart(entry.id(), entry.type(), coverageNames.get(entry.coverageVersionId()),
				entry.amount(), entry.calculation().formula(), entry.recordedOn());
	}

	private static PolicyPage.DocumentPart document(DocumentRepository.WithSignature each) {
		Document document = each.document();
		return new PolicyPage.DocumentPart(document.getId(), document.getType(), document.getTitle(),
				signature(each.signature()));
	}

	private static PolicyPage.SignaturePart signature(Signature signature) {
		return signature == null ? null
				: new PolicyPage.SignaturePart(signature.getStatus(), signature.getMethod(), signature.getSignedAt());
	}

	private static PolicyPage.PaymentPart payment(Payment payment) {
		return new PolicyPage.PaymentPart(payment.getId(), payment.getAmount(), payment.getStatus(),
				payment.getCreatedAt(), payment.getCompletedAt(), payment.getCardBrand(), payment.getCardLast4(),
				payment.getFailureReason());
	}

}
