package com.policytrace.cancellation;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import org.springframework.web.util.HtmlUtils;

import com.policytrace.policy.Policy;
import com.policytrace.pricing.CancelledBy;

/** One page of HTML about a cancelled policy. Nobody has to sign it. Every value passes through {@link #text}. */
final class CancellationDocument {

	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US);

	private CancellationDocument() {
	}

	static String html(Policy policy, CancellationPreview money, String reason) {
		StringBuilder rows = new StringBuilder();
		money.credits()
			.forEach(credit -> rows.append(row(credit.coverageName() + ", unused days: " + credit.formula(),
					money(credit.amount()))));
		if (money.fee() != null) {
			rows.append(row("Early cancellation fee: " + money.fee().formula(), money(money.fee().amount())));
		}
		if (money.unpaid().signum() != 0) {
			rows.append(row(money.unpaid().signum() > 0 ? "Not paid before" : "Credit from before",
					money(money.unpaid())));
		}
		rows.append(row(switch (money.result()) {
			case REFUND -> "We send back";
			case DUE -> "Still to pay";
			case NOTHING -> "Nothing to pay and nothing to send back";
		}, money(money.amount())));
		return """
				<!DOCTYPE html>
				<html lang="en">
				<head>
				<meta charset="utf-8">
				<title>%1$s</title>
				<style>
				body { font-family: Arial, sans-serif; font-size: 11pt; color: #1f2933; margin: 32px; }
				h1 { font-size: 18pt; margin: 0 0 4px; }
				h2 { font-size: 12pt; margin: 20px 0 6px; }
				table { width: 100%%; border-collapse: collapse; }
				td { padding: 6px 0; border-bottom: 1px solid #d9e2ec; }
				td.amount { text-align: right; }
				.note { color: #52606d; font-size: 9pt; }
				</style>
				</head>
				<body>
				<h1>Cancellation</h1>
				<p class="note">Policy %2$s. This policy is fictional. It gives no real insurance cover.</p>
				<table>
				%3$s</table>
				<h2>What this costs or gives back</h2>
				<table>
				%4$s</table>
				</body>
				</html>
				""".formatted(text(title(policy)), text(policy.getNumber()), details(policy, money, reason), rows);
	}

	static String title(Policy policy) {
		return "Cancellation of policy " + policy.getNumber();
	}

	private static String details(Policy policy, CancellationPreview money, String reason) {
		return row("Customer", policy.getCustomer().getBusinessName())
				+ row("Cancelled from (this day is not covered)", date(money.cancelledOn()))
				+ row("Asked by", money.cancelledBy() == CancelledBy.CUSTOMER ? "The customer" : "The insurer")
				+ row("Reason", reason);
	}

	private static String row(String name, String value) {
		return "<tr><td>" + text(name) + "</td><td class=\"amount\">" + text(value) + "</td></tr>\n";
	}

	private static String text(String value) {
		return HtmlUtils.htmlEscape(value, "UTF-8");
	}

	private static String date(LocalDate date) {
		return DATE.format(date);
	}

	private static String money(BigDecimal amount) {
		return (amount.signum() < 0 ? "-" : "") + String.format(Locale.US, "$%,.2f", amount.abs());
	}

}
