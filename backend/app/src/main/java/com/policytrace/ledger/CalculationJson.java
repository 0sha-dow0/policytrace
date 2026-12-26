package com.policytrace.ledger;

import java.math.BigDecimal;
import java.time.LocalDate;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import com.policytrace.pricing.Calculation;
import com.policytrace.pricing.Percentage;
import com.policytrace.pricing.Proration;

/**
 * The calculation as it is saved with every entry. Money and percentages are strings, so no program can round
 * them. Written out by hand, because pricing has no JSON annotations and saved records must not change shape
 * when a class or a setting does.
 */
final class CalculationJson {

	private static final JsonMapper JSON = JsonMapper.shared();

	private CalculationJson() {
	}

	static String write(Calculation calculation) {
		ObjectNode json = JSON.createObjectNode();
		switch (calculation) {
			case Proration p -> json.put("kind", "PRORATION")
				.put("yearlyPrice", p.yearlyPrice().toPlainString())
				.put("days", p.days())
				.put("termDays", p.termDays())
				.put("from", p.from().toString())
				.put("to", p.to().toString());
			case Percentage p -> json.put("kind", "PERCENTAGE")
				.put("percent", p.percent().toPlainString())
				.put("base", p.base().toPlainString());
		}
		json.put("unrounded", calculation.unrounded().toPlainString());
		json.put("result", calculation.result().toPlainString());
		return JSON.writeValueAsString(json);
	}

	static Calculation read(String text) {
		JsonNode json = JSON.readTree(text);
		String kind = json.required("kind").stringValue();
		return switch (kind) {
			case "PRORATION" -> new Proration(decimal(json, "yearlyPrice"), json.required("days").intValue(),
					json.required("termDays").intValue(), date(json, "from"), date(json, "to"),
					decimal(json, "unrounded"), decimal(json, "result"));
			case "PERCENTAGE" -> new Percentage(decimal(json, "percent"), decimal(json, "base"),
					decimal(json, "unrounded"), decimal(json, "result"));
			default -> throw new IllegalArgumentException("Unknown kind of calculation: " + kind);
		};
	}

	/** Fails when the value is a JSON number instead of a string. */
	private static BigDecimal decimal(JsonNode json, String field) {
		return new BigDecimal(json.required(field).stringValue());
	}

	private static LocalDate date(JsonNode json, String field) {
		return LocalDate.parse(json.required(field).stringValue());
	}

}
