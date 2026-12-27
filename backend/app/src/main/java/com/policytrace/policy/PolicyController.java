package com.policytrace.policy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import jakarta.validation.Valid;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.policytrace.auth.AppUser;
import com.policytrace.web.ReasonedChange;
import com.policytrace.web.RequestKey;

/** Who may call what is in SecurityConfig. Whose policy it is, is checked in {@link Policies}. */
@Tag(name = "Policies")
@RestController
@RequestMapping("/api")
class PolicyController {

	record QuoteView(LocalDate startDate, LocalDate endDate, int termDays, BigDecimal limitAmount,
			String basePriceFormula, List<QuoteLine> coverages, BigDecimal total) {

		static QuoteView of(Quote quote) {
			return new QuoteView(quote.term().start(), quote.term().end(), quote.term().days(),
					quote.limit().amount(), quote.base().formula(), quote.coverages().stream().map(QuoteLine::of).toList(),
					quote.total());
		}
	}

	record QuoteLine(String code, String name, BigDecimal annualPrice, BigDecimal charge, String formula) {

		static QuoteLine of(Quote.PricedCoverage coverage) {
			return new QuoteLine(coverage.code(), coverage.name(), coverage.annualPrice(), coverage.charge().amount(),
					coverage.charge().calculation().formula());
		}
	}

	private final Quotes quotes;

	private final PolicyIssuer issuer;

	private final PolicyWithdrawal withdrawal;

	private final PolicyViews views;

	private final Statements statements;

	private final Explanations explanations;

	private final PolicyHistory history;

	PolicyController(Quotes quotes, PolicyIssuer issuer, PolicyWithdrawal withdrawal, PolicyViews views,
			Statements statements, Explanations explanations, PolicyHistory history) {
		this.quotes = quotes;
		this.issuer = issuer;
		this.withdrawal = withdrawal;
		this.views = views;
		this.statements = statements;
		this.explanations = explanations;
		this.history = history;
	}

	@Operation(summary = "Price a policy without saving anything (broker)")
	@PostMapping("/quotes")
	QuoteView quote(@Valid @RequestBody NewPolicy request) {
		return QuoteView.of(quotes.price(request));
	}

	@Operation(summary = "Issue a policy, which then waits for its signature (broker)")
	@PostMapping("/policies")
	@ResponseStatus(HttpStatus.CREATED)
	PolicyPage issue(@AuthenticationPrincipal AppUser user,
			@RequestHeader(name = RequestKey.HEADER, required = false) String key,
			@Valid @RequestBody NewPolicy request) {
		return issuer.issue(user, request, new RequestKey(user.id(), key, "POST /api/policies"));
	}

	@Operation(summary = "All policies for the broker, their own for a policyholder")
	@GetMapping("/policies")
	List<PolicyViews.Row> list(@AuthenticationPrincipal AppUser user) {
		return views.list(user);
	}

	@Operation(summary = "Everything on the page of one policy")
	@GetMapping("/policies/{id}")
	PolicyPage page(@AuthenticationPrincipal AppUser user, @PathVariable long id) {
		return views.page(user, id);
	}

	@Operation(summary = "The documents of a policy, as signed")
	@GetMapping("/policies/{id}/documents")
	List<PolicyViews.DocumentWithContent> documents(@AuthenticationPrincipal AppUser user, @PathVariable long id) {
		return views.documents(user, id);
	}

	@Operation(summary = "Every charge, credit, payment and refund with the balance after it")
	@GetMapping("/policies/{id}/statement")
	Statements.Statement statement(@AuthenticationPrincipal AppUser user, @PathVariable long id) {
		return statements.of(user, id);
	}

	@Operation(summary = "Who did what and when, newest first")
	@GetMapping("/policies/{id}/history")
	List<PolicyHistory.Event> history(@AuthenticationPrincipal AppUser user, @PathVariable long id) {
		return history.of(user, id);
	}

	@Operation(summary = "Why an amount is what it is, and what it belongs to")
	@GetMapping("/ledger-entries/{id}/explanation")
	Explanations.Explanation explain(@AuthenticationPrincipal AppUser user, @PathVariable long id) {
		return explanations.of(user, id);
	}

	@Operation(summary = "Take back a policy that is not active yet (broker)")
	@PostMapping("/policies/{id}/withdraw")
	PolicyPage withdraw(@AuthenticationPrincipal AppUser user, @PathVariable long id,
			@RequestHeader(name = RequestKey.HEADER, required = false) String key,
			@Valid @RequestBody ReasonedChange request) {
		return withdrawal.withdraw(user, id, request.version(), request.reason(),
				new RequestKey(user.id(), key, "POST /api/policies/" + id + "/withdraw"));
	}

}
