package com.policytrace.pricing;

import java.math.BigDecimal;

/** Business types and their yearly rate per $1,000 of sales. Fictional rates (SPEC 3). */
public enum BusinessType {

	SHOP("3.65"), BAKERY("7.30"), RESTAURANT("14.60");

	private final BigDecimal ratePerThousand;

	BusinessType(String ratePerThousand) {
		this.ratePerThousand = new BigDecimal(ratePerThousand);
	}

	public BigDecimal ratePerThousand() {
		return ratePerThousand;
	}

}
