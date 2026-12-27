package com.policytrace.cancellation;

import static com.policytrace.policy.PolicyDocument.row;
import static com.policytrace.policy.PolicyDocument.section;

import com.policytrace.policy.Policy;
import com.policytrace.policy.PolicyDocument;
import com.policytrace.policy.Wording;
import com.policytrace.pricing.CancelledBy;

/** The page about a cancelled policy: who asked, from when, and what goes back. Nobody has to sign it. */
final class CancellationDocument {

	private CancellationDocument() {
	}

	static String html(Policy policy, CancellationPreview money, String reason) {
		return PolicyDocument.page("Cancellation, policy " + policy.getNumber(), "Cancellation", policy,
				section("Cancelled policy", row("Customer", policy.getCustomer().getBusinessName())
						+ row("Cancelled from (this day is not covered)", Wording.date(money.cancelledOn()))
						+ row("Asked by", money.cancelledBy() == CancelledBy.CUSTOMER ? "The customer" : "The insurer")
						+ row("Reason", reason)) + section("What goes back", amounts(money)));
	}

	private static String amounts(CancellationPreview money) {
		StringBuilder rows = new StringBuilder();
		money.credits()
			.forEach(credit -> rows.append(row(credit.coverageName() + ", unused days: " + credit.formula(),
					Wording.money(credit.amount()))));
		if (money.fee() != null) {
			rows.append(row("Early cancellation fee: " + money.fee().formula(), Wording.money(money.fee().amount())));
		}
		if (money.unpaid().signum() != 0) {
			rows.append(row(money.unpaid().signum() > 0 ? "Not paid before" : "Credit from before",
					Wording.money(money.unpaid())));
		}
		return rows + row(switch (money.result()) {
			case REFUND -> "We send back";
			case DUE -> "Still to pay";
			case NOTHING -> "Nothing to pay and nothing to send back";
		}, Wording.money(money.amount()));
	}

}
