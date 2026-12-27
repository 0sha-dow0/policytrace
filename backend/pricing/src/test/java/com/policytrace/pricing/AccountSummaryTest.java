package com.policytrace.pricing;

import static com.policytrace.pricing.AccountSummary.LineState.IN_PROGRESS;
import static com.policytrace.pricing.AccountSummary.LineState.OPEN;
import static com.policytrace.pricing.AccountSummary.LineState.SETTLED;
import static com.policytrace.pricing.TestValues.money;
import static com.policytrace.pricing.TestValues.refused;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.policytrace.pricing.AccountSummary.Line;
import com.policytrace.pricing.AccountSummary.LineState;

/** SPEC 4.2 and 4.3: balance, open lines and lines in progress. */
class AccountSummaryTest {

	@Test
	void aNewPolicyOwesNothing() {
		assertSummary(AccountSummary.of(List.of(), money("0"), money("0")), "0.00", "0.00", "0.00");
	}

	/** SPEC 4.4: $1,000.00 paid, then corrected from Jun 15 to Jun 8. */
	@Test
	void theDebriefScenarioLeaves35DollarsDue() {
		AccountSummary summary = AccountSummary.of(List.of(line("3650.00", SETTLED), line("1000.00", SETTLED),
				line("-1000.00", OPEN), line("1035.00", OPEN)), money("4650.00"), money("0.00"));

		assertSummary(summary, "35.00", "35.00", "0.00");
		assertEquals(money("35.00"), summary.amountDue());
		assertEquals(money("0.00"), summary.credit());
	}

	/** SPEC 15: cancelled Oct 1 by the insurer with $35 unpaid. */
	@Test
	void unpaidLinesAreNettedWithTheCancellation() {
		AccountSummary summary = AccountSummary.of(
				List.of(line("3650.00", SETTLED), line("1000.00", SETTLED), line("-1000.00", OPEN),
						line("1035.00", OPEN), line("-920.00", OPEN), line("-460.00", OPEN)),
				money("4650.00"), money("0.00"));

		assertSummary(summary, "-1345.00", "-1345.00", "0.00");
		assertEquals(money("1345.00"), summary.credit());
		assertEquals(money("0.00"), summary.amountDue());
	}

	@Test
	void aLineInProgressIsOwedButCannotBePaidTwice() {
		AccountSummary summary = AccountSummary.of(List.of(line("3650.00", IN_PROGRESS), line("35.00", OPEN)),
				money("0.00"), money("0.00"));

		assertSummary(summary, "3685.00", "35.00", "3650.00");
		assertEquals(money("35.00"), summary.amountDue());
	}

	/** Unpaid is everything the customer still owes, whether a payment page is open or not. */
	@Test
	void whatIsNotPaidYetIncludesAPaymentUnderWay() {
		assertUnpaid("9125.00", line("7300.00", IN_PROGRESS), line("1825.00", IN_PROGRESS));
		assertUnpaid("9125.00", line("7300.00", IN_PROGRESS), line("1825.00", OPEN));
		assertUnpaid("9125.00", line("7300.00", OPEN), line("1825.00", OPEN));
		assertUnpaid("80.00", line("100.00", IN_PROGRESS), line("-20.00", OPEN));
		assertUnpaid("0.00", line("-920.00", IN_PROGRESS));
		assertUnpaid("0.00");
	}

	/** What goes back to the customer, whether it is already on its way or not. */
	@Test
	void whatIsOwedBackIncludesARefundUnderWay() {
		assertOwedBack("920.00", line("-920.00", IN_PROGRESS));
		assertOwedBack("25.00", line("-1000.00", OPEN), line("975.00", OPEN));
		assertOwedBack("0.00", line("35.00", OPEN));
		assertOwedBack("0.00");
	}

	/** Stripe takes no payment under $0.50. */
	@Test
	void anAmountDueUnder50CentsIsTooSmallToPay() {
		assertTooSmall(true, line("0.01", OPEN));
		assertTooSmall(true, line("0.49", OPEN));
		assertTooSmall(false, line("0.50", OPEN));
		assertTooSmall(false, line("-0.03", OPEN));
		assertTooSmall(false, line("0.03", IN_PROGRESS));
		assertTooSmall(false);
	}

	@Test
	void afterTheRefundNothingIsOpen() {
		AccountSummary summary = AccountSummary.of(
				List.of(line("3650.00", SETTLED), line("-920.00", SETTLED), line("92.00", SETTLED)), money("3650.00"),
				money("828.00"));

		assertSummary(summary, "0.00", "0.00", "0.00");
	}

	@Test
	void refusesLinesThatDoNotMatchTheMoneyMoved() {
		refused("The balance does not match the open lines and the lines in progress.",
				() -> AccountSummary.of(List.of(line("3650.00", SETTLED)), money("3649.99"), money("0.00")));
		refused("The balance does not match the open lines and the lines in progress.",
				() -> new AccountSummary(money("10.00"), money("5.00"), money("4.00")));
	}

	@Test
	void refusesBadInput() {
		refused("The list of lines is missing.", () -> AccountSummary.of(null, money("0.00"), money("0.00")));
		refused("The paid total is missing.", () -> AccountSummary.of(List.of(), null, money("0.00")));
		refused("The paid total cannot be negative.",
				() -> AccountSummary.of(List.of(), money("-1.00"), money("0.00")));
		refused("The refunded total cannot be negative.",
				() -> AccountSummary.of(List.of(), money("0.00"), money("-1.00")));
		refused("The line amount can have at most 2 decimals.", () -> line("1.001", OPEN));
		refused("The line state is missing.", () -> line("1.00", null));
	}

	private static void assertUnpaid(String unpaid, Line... lines) {
		assertEquals(money(unpaid), AccountSummary.of(List.of(lines), money("0.00"), money("0.00")).unpaid());
	}

	private static void assertOwedBack(String owedBack, Line... lines) {
		assertEquals(money(owedBack), AccountSummary.of(List.of(lines), money("0.00"), money("0.00")).owedBack());
	}

	private static void assertTooSmall(boolean tooSmall, Line... lines) {
		assertEquals(tooSmall, AccountSummary.of(List.of(lines), money("0.00"), money("0.00")).tooSmallToPay());
	}

	private static void assertSummary(AccountSummary summary, String balance, String open, String inProgress) {
		assertEquals(new AccountSummary(money(balance), money(open), money(inProgress)), summary);
	}

	private static Line line(String amount, LineState state) {
		return new Line(money(amount), state);
	}

}
