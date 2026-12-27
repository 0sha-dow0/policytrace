package com.policytrace.policy;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import io.swagger.v3.oas.annotations.media.Schema;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.policytrace.auth.AppUser;
import com.policytrace.pricing.AddOn;
import com.policytrace.pricing.BasePremium;
import com.policytrace.pricing.BusinessType;
import com.policytrace.pricing.CancelledBy;
import com.policytrace.pricing.CoverageLimit;
import com.policytrace.signing.SigningMethod;

/** Who did what to a policy, in words for people. Only reads. {@link PolicyEvents} writes it. */
@Component
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
class PolicyHistory {

	/**
	 * The names are the contract with the frontend.
	 *
	 * @param who null when a service did it
	 * @param service a tag such as service:stripe, or null
	 */
	@Schema(name = "HistoryEvent")
	record Event(long id, EventType type, String title, String who, String service, LocalDate recordedOn,
			Instant recordedAt, String reason, List<Detail> details) {
	}

	/** @param before null for a value that replaces nothing, such as the amount of a payment */
	record Detail(String label, String before, String after) {
	}

	private static final String EVENTS = """
			select e.*, case u.role when 'BROKER' then 'Broker' else c.business_name end as who
			from policy_events e
			left join users u on u.id = e.actor_id
			left join customers c on c.id = u.customer_id
			""";

	private final Policies policies;

	private final CoverageRepository coverages;

	private final JdbcClient jdbc;

	private final JsonMapper json;

	PolicyHistory(Policies policies, CoverageRepository coverages, JdbcClient jdbc, JsonMapper json) {
		this.policies = policies;
		this.coverages = coverages;
		this.jdbc = jdbc;
		this.json = json;
	}

	/** Newest first. */
	List<Event> of(AppUser user, long policyId) {
		policies.visible(user, policyId);
		return all(policyId);
	}

	Event event(long policyId, long eventId) {
		return all(policyId).stream().filter(event -> event.id() == eventId).findFirst().orElseThrow();
	}

	private List<Event> all(long policyId) {
		Map<Long, String> coverageNames = new HashMap<>();
		coverages.findByPolicyIdOrderById(policyId).forEach(each -> coverageNames.put(each.getId(), each.getName()));
		return jdbc.sql(EVENTS + "where e.policy_id = ? order by e.id desc")
			.param(policyId)
			.query((rs, row) -> event(rs, coverageNames))
			.list();
	}

	/**
	 * How the yearly price of the main cover was calculated right after this event: the values of now, with every later
	 * correction taken back. An event names the old business type and limit, but not their rates. So if the price list
	 * ever changes, this can lead to another price than the one that was charged.
	 */
	BasePremium priceAfter(Policy policy, long eventId) {
		BasePremium now = policy.basePremium();
		BigDecimal sales = now.annualSales();
		BigDecimal rate = now.ratePerThousand();
		BigDecimal factor = now.limitFactor();
		List<String> later = jdbc.sql("""
				select details from policy_events where policy_id = ? and type = 'PRICE_CORRECTED' and id > ?
				order by id desc
				""").params(policy.getId(), eventId).query(String.class).list();
		for (String saved : later) {
			JsonNode corrected = json.readTree(saved);
			if (corrected.has("annualSales")) {
				sales = new BigDecimal(corrected.get("annualSales").get("old").asString());
			}
			if (corrected.has("businessType")) {
				rate = BusinessType.valueOf(corrected.get("businessType").get("old").asString()).ratePerThousand();
			}
			if (corrected.has("limit")) {
				factor = CoverageLimit.valueOf(corrected.get("limit").get("old").asString()).factor();
			}
		}
		return BasePremium.of(sales, rate, factor);
	}

	private Event event(ResultSet rs, Map<Long, String> coverageNames) throws SQLException {
		EventType type = EventType.valueOf(rs.getString("type"));
		String saved = rs.getString("details");
		JsonNode details = saved == null ? json.createObjectNode() : json.readTree(saved);
		return new Event(rs.getLong("id"), type, title(type, details), rs.getString("who"),
				rs.getString("actor_service"), rs.getObject("recorded_on", LocalDate.class),
				rs.getObject("recorded_at", OffsetDateTime.class).toInstant(), rs.getString("reason"),
				details(type, details, coverageNames));
	}

	private static String title(EventType type, JsonNode details) {
		return switch (type) {
			case ISSUED -> "Policy issued";
			case WITHDRAWN -> "Policy withdrawn";
			case SIGNED -> SigningMethod.DEMO.name().equals(details.path("method").asString(null)) ? "Signed (demo)"
					: "Signed with DocuSign";
			case SIGNED_ON_PAPER -> "Paper signature recorded (simulated)";
			case SIGNATURE_DECLINED -> "Signature declined";
			case PAID -> "Payment received";
			case PAYMENT_DECLINED -> "Card declined";
			case PAYMENT_CLOSED -> "Payment page closed";
			case PAYMENT_SENT_BACK -> "Payment sent back";
			case COVERAGE_ADDED -> "Coverage added";
			case COVERAGE_WITHDRAWN -> "Added coverage withdrawn";
			case DATE_CORRECTED -> "Coverage date corrected";
			case PRICE_CORRECTED -> "Price corrected";
			case CUSTOMER_CORRECTED -> "Customer details corrected";
			case CANCELLED -> "Policy cancelled";
			case CREDIT_REFUND_APPROVED -> "Refund of the credit approved";
			case REFUND_REQUESTED -> "Refund prepared";
			case REFUND_CLOSED -> "Refund replaced, because the amount changed";
			case REFUND_CONFIRMED -> "Card for the refund chosen";
			case REFUND_SUCCEEDED -> "Refund paid out";
			case REFUND_FAILED -> "Refund failed";
		};
	}

	private static List<Detail> details(EventType type, JsonNode details, Map<Long, String> coverageNames) {
		String coverage = coverageNames.get(details.path("coverage").asLong(0));
		List<Detail> found = new ArrayList<>();
		add(found, details, "amount", "Amount", PolicyHistory::money);
		add(found, details, "effectiveDate",
				(coverage == null ? addOn(details.path("code").asString(null)) : coverage) + " starts",
				PolicyHistory::date);
		if (type == EventType.COVERAGE_WITHDRAWN) {
			found.add(new Detail("Coverage", null, coverage));
		}
		add(found, details, "annualSales", "Yearly sales", PolicyHistory::money);
		add(found, details, "businessType", "Business type", value -> firstLetterUp(BusinessType.valueOf(value).name()));
		add(found, details, "limit", "Coverage limit", value -> Wording.money(CoverageLimit.valueOf(value).amount()));
		add(found, details, "yearlyPrice", "Yearly price", PolicyHistory::money);
		add(found, details, "businessName", "Business name", value -> value);
		add(found, details, "contactEmail", "Contact email", value -> value);
		add(found, details, "cancelledOn", "Cancelled from", PolicyHistory::date);
		add(found, details, "cancelledBy", "Asked by",
				value -> CancelledBy.valueOf(value) == CancelledBy.CUSTOMER ? "The customer" : "The insurer");
		return found;
	}

	/** A corrected value was saved as its old and its new one. */
	private static void add(List<Detail> found, JsonNode details, String name, String label,
			Function<String, String> words) {
		JsonNode value = details.get(name);
		if (value == null) {
			return;
		}
		found.add(value.isObject()
				? new Detail(label, words.apply(value.get("old").asString()), words.apply(value.get("new").asString()))
				: new Detail(label, null, words.apply(value.asString())));
	}

	private static String money(String value) {
		return Wording.money(new BigDecimal(value));
	}

	private static String date(String value) {
		return Wording.date(LocalDate.parse(value));
	}

	private static String addOn(String code) {
		return code == null ? "Coverage" : AddOn.valueOf(code).title();
	}

	private static String firstLetterUp(String name) {
		return name.charAt(0) + name.substring(1).toLowerCase(Locale.ROOT);
	}

}
