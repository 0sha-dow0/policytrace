package com.policytrace.pricing;

import java.math.BigDecimal;

/** Extra coverages with a fixed yearly price. Fictional prices (SPEC 3). */
public enum AddOn {

	HIRED_AUTO("Hired and non-owned auto", "1825.00"), LIQUOR_LIABILITY("Liquor liability", "1200.00");

	private final String title;

	private final BigDecimal yearlyPrice;

	AddOn(String title, String yearlyPrice) {
		this.title = title;
		this.yearlyPrice = new BigDecimal(yearlyPrice);
	}

	public String title() {
		return title;
	}

	public BigDecimal yearlyPrice() {
		return yearlyPrice;
	}

}
