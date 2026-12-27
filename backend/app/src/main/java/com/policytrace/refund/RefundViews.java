package com.policytrace.refund;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.policytrace.payment.Payment;
import com.policytrace.payment.PaymentRepository;
import com.policytrace.pricing.CancelledBy;

/** What people see of refunds. Only reads. The names are the contract with the frontend. */
@Component
@Transactional(readOnly = true)
public class RefundViews {

	/** @param cancellation null when the policy is not cancelled */
	public record OfPolicy(List<View> refunds, CancellationPart cancellation) {
	}

	public record View(long id, long policyId, BigDecimal amount, RefundStatus status, Instant createdAt,
			Instant completedAt, List<PartView> parts, boolean demo) {
	}

	/** @param reason why it failed */
	public record PartView(String cardBrand, String cardLast4, BigDecimal amount, RefundPartStatus status,
			String reason) {
	}

	public record CancellationPart(LocalDate cancelledOn, CancelledBy cancelledBy, String reason) {
	}

	private final RefundRepository refunds;

	private final RefundPartRepository parts;

	private final PaymentRepository payments;

	private final JdbcClient jdbc;

	RefundViews(RefundRepository refunds, RefundPartRepository parts, PaymentRepository payments, JdbcClient jdbc) {
		this.refunds = refunds;
		this.parts = parts;
		this.payments = payments;
		this.jdbc = jdbc;
	}

	/** For the policy page. Refunds are newest first. A change to the policy must be flushed first. */
	public OfPolicy of(long policyId) {
		return new OfPolicy(views(refunds.findByPolicyIdOrderByIdDesc(policyId)), cancellation(policyId));
	}

	View one(long refundId) {
		return views(List.of(refunds.findById(refundId).orElseThrow())).getFirst();
	}

	private List<View> views(List<Refund> found) {
		List<RefundPart> all = parts.findByRefundIdInOrderById(found.stream().map(Refund::getId).toList());
		Map<Long, Payment> cards = payments.findAllById(all.stream().map(RefundPart::getPaymentId).toList())
			.stream()
			.collect(Collectors.toMap(Payment::getId, Function.identity()));
		Map<Long, List<PartView>> ofRefund = all.stream()
			.collect(Collectors.groupingBy(RefundPart::getRefundId,
					Collectors.mapping(part -> view(part, cards.get(part.getPaymentId())), Collectors.toList())));
		return found.stream()
			.map(refund -> new View(refund.getId(), refund.getPolicyId(), refund.getAmount(), refund.getStatus(),
					refund.getCreatedAt(), refund.getCompletedAt(), ofRefund.getOrDefault(refund.getId(), List.of()),
					refund.isDemo()))
			.toList();
	}

	private static PartView view(RefundPart part, Payment payment) {
		return new PartView(payment.getCardBrand(), payment.getCardLast4(), part.getAmount(), part.getStatus(),
				part.getFailureReason());
	}

	private CancellationPart cancellation(long policyId) {
		return jdbc.sql("""
				select p.cancelled_on, p.cancelled_by, e.reason from policies p
				join policy_events e on e.policy_id = p.id and e.type = 'CANCELLED'
				where p.id = :policyId and p.status = 'CANCELLED'
				""")
			.param("policyId", policyId)
			.query((rs, row) -> new CancellationPart(rs.getObject("cancelled_on", LocalDate.class),
					CancelledBy.valueOf(rs.getString("cancelled_by")), rs.getString("reason")))
			.optional()
			.orElse(null);
	}

}
