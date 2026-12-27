package com.policytrace.policy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

import com.policytrace.pricing.DateCorrection;
import com.policytrace.pricing.Proration;

/** How money, dates and corrections are written for people. The amounts all come from the pricing module. */
public final class Wording {

	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US);

	private Wording() {
	}

	/** Like $1,825.00 or, for a credit, -$920.00. */
	public static String money(BigDecimal amount) {
		return (amount.signum() < 0 ? "-" : "") + String.format(Locale.US, "$%,.2f", amount.abs());
	}

	public static String date(LocalDate date) {
		return DATE.format(date);
	}

	/** Like: Your Liquor liability coverage started Jun 8, 2026, not Jun 15, 2026. That is 7 more days: $23.02 more. */
	static String dateCorrected(String coverage, DateCorrection correction, LocalDate today) {
		Proration before = (Proration) correction.reversal().calculation();
		Proration after = (Proration) correction.rebill().calculation();
		int days = after.days() - before.days();
		return "Your " + coverage + " coverage " + (after.from().isAfter(today) ? "starts " : "started ")
				+ date(after.from()) + ", not " + date(before.from()) + ". That is " + Math.abs(days)
				+ (days > 0 ? " more " : " fewer ") + (Math.abs(days) == 1 ? "day" : "days") + ": "
				+ moreOrLess(correction.difference()) + ".";
	}

	/**
	 * Like: Your yearly sales are $600,000.00, not $500,000.00. That makes your yearly premium $4,380.00, not
	 * $3,650.00: $730.00 more.
	 *
	 * @param changes one sentence for each value that was wrong
	 */
	static String priceCorrected(List<String> changes, BigDecimal oldPrice, BigDecimal newPrice,
			BigDecimal difference) {
		String result = difference.signum() == 0 ? "Your yearly premium stays " + money(newPrice) + "."
				: "That makes your yearly premium " + money(newPrice) + ", not " + money(oldPrice) + ": "
						+ moreOrLess(difference) + ".";
		return String.join(" ", changes) + " " + result;
	}

	private static String moreOrLess(BigDecimal difference) {
		return money(difference.abs()) + (difference.signum() > 0 ? " more" : " less");
	}

}
