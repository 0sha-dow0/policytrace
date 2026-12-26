package com.policytrace.policy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import org.springframework.web.util.HtmlUtils;

import com.policytrace.signing.SigningGateway;

/**
 * The one page the customer signs. Plain HTML that DocuSign can turn into a PDF. Every value passes through
 * {@link #text}, so a name can never become HTML. DocuSign puts its button on the white text at the end, and
 * covers the empty space above it.
 */
final class PolicyDocument {

	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US);

	private PolicyDocument() {
	}

	static String html(String number, Quote quote) {
		StringBuilder rows = new StringBuilder();
		for (Quote.PricedCoverage coverage : quote.coverages()) {
			rows.append(row(coverage.name(), money(coverage.annualPrice())));
		}
		return """
				<!DOCTYPE html>
				<html lang="en">
				<head>
				<meta charset="utf-8">
				<title>Policy %1$s</title>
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
				<h1>General liability policy</h1>
				<p class="note">Policy %1$s. This policy is fictional. It gives no real insurance cover.</p>
				<h2>Policy</h2>
				<table>
				%2$s</table>
				<h2>Coverages and yearly prices</h2>
				<table>
				%3$s</table>
				<h2>How the general liability price was calculated</h2>
				<p>Annual sales / 1,000 x rate x limit factor:<br>%4$s</p>
				<h2>Signature</h2>
				<p>I accept this policy and its price for %5$s.</p>
				<p style="margin-top: 50px; color: #ffffff">%6$s</p>
				</body>
				</html>
				""".formatted(text(number), details(quote), rows + row("Total for one year", money(quote.total())),
				text(quote.base().formula()), text(quote.customer().getBusinessName()), SigningGateway.SIGN_HERE);
	}

	private static String details(Quote quote) {
		return row("Customer", quote.customer().getBusinessName())
				+ row("Starts on", date(quote.term().start()))
				+ row("Ends on (this day is not covered)", date(quote.term().end()))
				+ row("Coverage limit", money(quote.limit().amount()));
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
		return String.format(Locale.US, "$%,.2f", amount);
	}

}
