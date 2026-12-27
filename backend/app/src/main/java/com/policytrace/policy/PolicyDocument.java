package com.policytrace.policy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import org.springframework.web.util.HtmlUtils;

import com.policytrace.pricing.Charge;
import com.policytrace.pricing.Total;
import com.policytrace.signing.SigningGateway;

/**
 * The one page about a policy or a change to it. Plain HTML that DocuSign can turn into a PDF. Every value passes
 * through {@link #text}, so a name can never become HTML. DocuSign puts its button on the white text at the end, and
 * covers the empty space above it.
 */
public final class PolicyDocument {

	private PolicyDocument() {
	}

	/** @param coverages all that the customer signs for */
	static String policy(Policy policy, List<Coverage> coverages) {
		StringBuilder prices = new StringBuilder();
		coverages.forEach(coverage -> prices.append(row(coverage.getName(), Wording.money(coverage.getAnnualPrice()))));
		BigDecimal total = Total.of(coverages.stream().map(Coverage::getAnnualPrice).toList());
		return page("Policy " + policy.getNumber(), "General liability policy", policy,
				section("Policy", row("Customer", policy.getCustomer().getBusinessName())
						+ row("Starts on", Wording.date(policy.getStartDate())) + endsOn(policy)
						+ row("Coverage limit", Wording.money(policy.getLimitAmount())))
						+ section("Coverages and yearly prices",
								prices + row("Total for one year", Wording.money(total)))
						+ "<h2>How the general liability price was calculated</h2>\n"
						+ "<p>Annual sales / 1,000 x rate x limit factor:<br>" + text(policy.basePremium().formula())
						+ "</p>\n" + signature(policy, "I accept this policy and its price"));
	}

	/** @param charge what is charged once this is signed */
	static String endorsement(Policy policy, Coverage coverage, LocalDate startsOn, Charge charge) {
		return page("Added coverage, policy " + policy.getNumber(), "Added coverage", policy,
				section("Added to the policy", row("Customer", policy.getCustomer().getBusinessName())
						+ row("Coverage", coverage.getName()) + row("Starts on", Wording.date(startsOn))
						+ endsOn(policy))
						+ section("Price", row("Yearly price", Wording.money(coverage.getAnnualPrice()))
								+ row("Until the policy ends", charge.calculation().formula()))
						+ signature(policy, "I accept this coverage and its price"));
	}

	/** Needs no signature. */
	static String correction(Policy policy, Correction correction, String reason) {
		String price = correction.basePriceFormula() == null ? ""
				: row("New yearly price", correction.basePriceFormula());
		return page("Correction, policy " + policy.getNumber(), "Correction", policy,
				"<p>" + text(correction.sentence()) + "</p>\n"
						+ section("Correction", row("Customer", policy.getCustomer().getBusinessName())
								+ row("Coverage", correction.coverage().getName()) + row("Reason", reason) + price)
						+ section("Charge", row("Before", correction.oldCharge().calculation().formula())
								+ row("Now", correction.newCharge().calculation().formula())));
	}

	public static String page(String title, String heading, Policy policy, String content) {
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
				<h1>%2$s</h1>
				<p class="note">Policy %3$s. This policy is fictional. It gives no real insurance cover.</p>
				%4$s</body>
				</html>
				""".formatted(text(title), text(heading), text(policy.getNumber()), content);
	}

	public static String section(String heading, String rows) {
		return "<h2>" + text(heading) + "</h2>\n<table>\n" + rows + "</table>\n";
	}

	private static String signature(Policy policy, String accepted) {
		return "<h2>Signature</h2>\n<p>" + accepted + " for " + text(policy.getCustomer().getBusinessName())
				+ ".</p>\n<p style=\"margin-top: 50px; color: #ffffff\">" + SigningGateway.SIGN_HERE + "</p>\n";
	}

	private static String endsOn(Policy policy) {
		return row("Ends on (this day is not covered)", Wording.date(policy.getEndDate()));
	}

	public static String row(String name, String value) {
		return "<tr><td>" + text(name) + "</td><td class=\"amount\">" + text(value) + "</td></tr>\n";
	}

	private static String text(String value) {
		return HtmlUtils.htmlEscape(value, "UTF-8");
	}

}
