package com.policytrace.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.policytrace.pricing.Percentage;
import com.policytrace.pricing.Proration;

class CalculationJsonTest {

	static final Proration PRORATION = new Proration(new BigDecimal("1825.00"), 200, 365, LocalDate.of(2026, 6, 15),
			LocalDate.of(2027, 1, 1), new BigDecimal("1000.0000000000"), new BigDecimal("1000.00"));

	static final Percentage PERCENTAGE = new Percentage(new BigDecimal("10"), new BigDecimal("1380.00"),
			new BigDecimal("138.0000000000"), new BigDecimal("138.00"));

	/** The two examples of the contract, without the line breaks. */
	static final String PRORATION_JSON = """
			{"kind":"PRORATION","yearlyPrice":"1825.00","days":200,"termDays":365,\
			"from":"2026-06-15","to":"2027-01-01","unrounded":"1000.0000000000","result":"1000.00"}""";

	static final String PERCENTAGE_JSON = """
			{"kind":"PERCENTAGE","percent":"10","base":"1380.00","unrounded":"138.0000000000","result":"138.00"}""";

	@Test
	void aProrationIsWrittenAsInTheContractAndReadBackTheSame() {
		assertThat(CalculationJson.write(PRORATION)).isEqualTo(PRORATION_JSON);
		assertThat(CalculationJson.read(PRORATION_JSON)).isEqualTo(PRORATION);
	}

	@Test
	void aPercentageIsWrittenAsInTheContractAndReadBackTheSame() {
		assertThat(CalculationJson.write(PERCENTAGE)).isEqualTo(PERCENTAGE_JSON);
		assertThat(CalculationJson.read(PERCENTAGE_JSON)).isEqualTo(PERCENTAGE);
	}

	@ParameterizedTest
	@ValueSource(strings = {
			// Money as a JSON number, which a program could have rounded.
			"""
			{"kind":"PERCENTAGE","percent":"10","base":1380.00,"unrounded":"138.0000000000","result":"138.00"}""",
			// A missing value.
			"""
			{"kind":"PERCENTAGE","percent":"10","unrounded":"138.0000000000","result":"138.00"}""",
			// Days with a fraction.
			"""
			{"kind":"PRORATION","yearlyPrice":"1825.00","days":200.5,"termDays":365,\
			"from":"2026-06-15","to":"2027-01-01","unrounded":"1000.0000000000","result":"1000.00"}""",
			"{\"kind\":\"GUESS\"}" })
	void anythingElseIsRefused(String json) {
		assertThatThrownBy(() -> CalculationJson.read(json)).isInstanceOf(RuntimeException.class);
	}

}
