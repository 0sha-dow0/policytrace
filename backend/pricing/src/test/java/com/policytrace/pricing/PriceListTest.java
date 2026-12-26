package com.policytrace.pricing;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/** The price list of SPEC 3, written out in full. Changing, adding or removing a price fails here. */
class PriceListTest {

	@Test
	void ratePerThousandOfSales() {
		assertEquals(List.of("SHOP 3.65", "BAKERY 7.30", "RESTAURANT 14.60"),
				Stream.of(BusinessType.values()).map(type -> type + " " + type.ratePerThousand()).toList());
	}

	@Test
	void limitsAndTheirFactors() {
		assertEquals(List.of("ONE_MILLION 1000000.00 x 1.0", "TWO_MILLION 2000000.00 x 1.2"),
				Stream.of(CoverageLimit.values())
					.map(limit -> limit + " " + limit.amount() + " x " + limit.factor())
					.toList());
	}

	@Test
	void addOnsAndTheirYearlyPrices() {
		assertEquals(
				List.of("HIRED_AUTO Hired and non-owned auto 1825.00", "LIQUOR_LIABILITY Liquor liability 1200.00"),
				Stream.of(AddOn.values())
					.map(addOn -> addOn + " " + addOn.title() + " " + addOn.yearlyPrice())
					.toList());
	}

}
