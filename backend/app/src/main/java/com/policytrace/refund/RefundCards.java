package com.policytrace.refund;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import com.policytrace.payment.Payment;
import com.policytrace.payment.PaymentRepository;
import com.policytrace.policy.Wording;
import com.policytrace.pricing.RefundPlan;
import com.policytrace.pricing.Total;
import com.policytrace.web.ApiException;

/** The cards a customer has used on a policy, and how much each can take back. */
@Component
class RefundCards {

	/** @param split null unless no single card can take the whole amount */
	record View(long refundId, BigDecimal amount, List<CardView> cards, List<SplitView> split) {
	}

	/** @param reason why this card cannot take the whole amount */
	record CardView(String cardId, String brand, String last4, BigDecimal canTake, boolean possible, String reason) {
	}

	record SplitView(String cardId, String brand, String last4, BigDecimal amount) {
	}

	private final PaymentRepository payments;

	private final RefundPartRepository parts;

	RefundCards(PaymentRepository payments, RefundPartRepository parts) {
		this.payments = payments;
		this.parts = parts;
	}

	View view(Refund refund) {
		Map<String, Payment> cards = cards(refund.getPolicyId());
		List<RefundPlan.Paid> paid = paid(refund.getPolicyId());
		Map<String, BigDecimal> canTake = RefundPlan.canTake(paid);
		boolean oneCardIsEnough = isEnough(canTake.values(), refund.getAmount());
		List<CardView> views = cards.entrySet().stream().map(card -> {
			BigDecimal most = canTake.get(card.getKey());
			boolean possible = most.compareTo(refund.getAmount()) >= 0;
			return new CardView(id(card.getValue()), card.getValue().getCardBrand(), card.getValue().getCardLast4(),
					most, possible, possible ? null : whyNot(paid, card.getKey(), most));
		}).toList();
		return new View(refund.getId(), refund.getAmount(), views,
				oneCardIsEnough ? null : split(cards, RefundPlan.split(paid, refund.getAmount())));
	}

	/** Calculated again when the customer confirms, with the policy locked. */
	List<RefundPlan.Part> plan(Refund refund, RefundChoice choice) {
		List<RefundPlan.Paid> paid = paid(refund.getPolicyId());
		Map<String, BigDecimal> canTake = RefundPlan.canTake(paid);
		if (choice.wantsSplit()) {
			if (isEnough(canTake.values(), refund.getAmount())) {
				throw ApiException.invalid("cardId", "One card can take the whole amount. Please choose it.");
			}
			return RefundPlan.split(paid, refund.getAmount());
		}
		String card = cards(refund.getPolicyId()).entrySet()
			.stream()
			.filter(each -> id(each.getValue()).equals(choice.cardId()))
			.map(Map.Entry::getKey)
			.findFirst()
			.orElseThrow(() -> ApiException.invalid("cardId", "Choose one of your cards."));
		if (canTake.get(card).compareTo(refund.getAmount()) < 0) {
			throw ApiException.invalid("cardId", whyNot(paid, card, canTake.get(card)));
		}
		return RefundPlan.toOneCard(paid, card, refund.getAmount());
	}

	/** Every payment with what already went back to it, also while that is still on its way. */
	List<RefundPlan.Paid> paid(long policyId) {
		Map<Long, List<BigDecimal>> returned = parts.findNotFailed(policyId)
			.stream()
			.collect(Collectors.groupingBy(RefundPart::getPaymentId,
					Collectors.mapping(RefundPart::getAmount, Collectors.toList())));
		return payments.findSuccessful(policyId)
			.stream()
			.map(payment -> new RefundPlan.Paid(payment.getId(), payment.getCardFingerprint(), payment.getAmount(),
					Total.of(returned.getOrDefault(payment.getId(), List.of()))))
			.toList();
	}

	/** By fingerprint, each with its first payment. */
	private Map<String, Payment> cards(long policyId) {
		Map<String, Payment> cards = new LinkedHashMap<>();
		payments.findSuccessful(policyId).forEach(payment -> cards.putIfAbsent(payment.getCardFingerprint(), payment));
		return cards;
	}

	private static List<SplitView> split(Map<String, Payment> cards, List<RefundPlan.Part> plan) {
		Map<String, List<BigDecimal>> amounts = plan.stream()
			.collect(Collectors.groupingBy(RefundPlan.Part::card, LinkedHashMap::new,
					Collectors.mapping(RefundPlan.Part::amount, Collectors.toList())));
		return amounts.entrySet().stream().map(card -> {
			Payment payment = cards.get(card.getKey());
			return new SplitView(id(payment), payment.getCardBrand(), payment.getCardLast4(), Total.of(card.getValue()));
		}).toList();
	}

	private static boolean isEnough(Collection<BigDecimal> canTake, BigDecimal amount) {
		return canTake.stream().anyMatch(most -> most.compareTo(amount) >= 0);
	}

	/** The number of the first payment with the card. The customer sees that payment anyway. */
	private static String id(Payment first) {
		return String.valueOf(first.getId());
	}

	private static String whyNot(List<RefundPlan.Paid> paid, String card, BigDecimal most) {
		if (most.signum() == 0) {
			return "Everything you paid with this card already went back to it.";
		}
		boolean someWentBack = paid.stream()
			.anyMatch(payment -> payment.card().equals(card) && payment.returned().signum() > 0);
		return "At most " + Wording.money(most) + " can go back to this card, because that is what "
				+ (someWentBack ? "is left of what " : "") + "you paid with it.";
	}

}
