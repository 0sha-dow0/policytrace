package com.policytrace.web;

import java.math.BigDecimal;

import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;

import org.springframework.boot.jackson.JacksonComponent;

/** Every BigDecimal in our answers is money, sent as text with 2 decimals, so no program can round it. */
@JacksonComponent
class MoneyAsText extends ValueSerializer<BigDecimal> {

	@Override
	public void serialize(BigDecimal amount, JsonGenerator json, SerializationContext context) {
		json.writeString(amount.setScale(2).toPlainString());
	}

}
