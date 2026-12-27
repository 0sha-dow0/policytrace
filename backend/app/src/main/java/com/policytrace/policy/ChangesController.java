package com.policytrace.policy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.function.Function;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.policytrace.auth.AppUser;
import com.policytrace.pricing.AddOn;
import com.policytrace.pricing.BusinessType;
import com.policytrace.pricing.CoverageLimit;
import com.policytrace.web.ApiException;
import com.policytrace.web.Reason;
import com.policytrace.web.ReasonedChange;
import com.policytrace.web.RequestKey;

/** Changes to a signed policy, each with a preview. Broker only, see SecurityConfig. */
@Tag(name = "Changes")
@RestController
@RequestMapping("/api")
class ChangesController {

	private static final String NO_VERSION = "The policy version is missing.";

	private static final String NO_COVERAGE = "Choose a coverage.";

	private static final String NO_DATE = "Choose a date.";

	private static final String AMOUNT = "\\d{1,10}(\\.\\d{1,2})?";

	private static final String NO_AMOUNT = "Enter an amount such as 500000.00.";

	record CoverageChoice(@NotNull(message = NO_COVERAGE) AddOn code,
			@NotNull(message = NO_DATE) LocalDate effectiveDate) {
	}

	record NewCoverage(@NotNull(message = NO_VERSION) Long version, @NotNull(message = NO_COVERAGE) AddOn code,
			@NotNull(message = NO_DATE) LocalDate effectiveDate) {
	}

	record DateChoice(@NotNull(message = NO_DATE) LocalDate effectiveDate) {
	}

	record NewDate(@NotNull(message = NO_VERSION) Long version, @NotNull(message = NO_DATE) LocalDate effectiveDate,
			@Reason String reason) {

		NewDate {
			reason = reason == null ? null : reason.strip();
		}
	}

	/** A value that is not sent stays as it is. */
	record PriceChoice(@Pattern(regexp = AMOUNT, message = NO_AMOUNT) String annualSales, BusinessType businessType,
			CoverageLimit limit) {
	}

	record NewPrice(@NotNull(message = NO_VERSION) Long version,
			@Pattern(regexp = AMOUNT, message = NO_AMOUNT) String annualSales, BusinessType businessType,
			CoverageLimit limit, @Reason String reason) {

		NewPrice {
			reason = reason == null ? null : reason.strip();
		}
	}

	private final AddedCoverages added;

	private final Corrections corrections;

	private final DateCorrections dates;

	private final PriceCorrections prices;

	private final CoverageRepository coverages;

	ChangesController(AddedCoverages added, Corrections corrections, DateCorrections dates, PriceCorrections prices,
			CoverageRepository coverages) {
		this.added = added;
		this.corrections = corrections;
		this.dates = dates;
		this.prices = prices;
		this.coverages = coverages;
	}

	@Operation(summary = "What an added coverage would cost (broker)")
	@PostMapping("/policies/{id}/coverages/preview")
	AddedCoverages.Preview previewCoverage(@AuthenticationPrincipal AppUser user, @PathVariable long id,
			@Valid @RequestBody CoverageChoice request) {
		return added.preview(user, id, request.code(), request.effectiveDate());
	}

	@Operation(summary = "Add a coverage, which then waits for its signature (broker)")
	@PostMapping("/policies/{id}/coverages")
	@ResponseStatus(HttpStatus.CREATED)
	PolicyPage addCoverage(@AuthenticationPrincipal AppUser user, @PathVariable long id,
			@RequestHeader(name = RequestKey.HEADER, required = false) String key,
			@Valid @RequestBody NewCoverage request) {
		return added.add(user, id, request.version(), request.code(), request.effectiveDate(),
				new RequestKey(user.id(), key, "POST /api/policies/" + id + "/coverages"));
	}

	@Operation(summary = "Take back an added coverage that is not signed yet (broker)")
	@PostMapping("/coverages/{id}/withdraw")
	PolicyPage withdrawCoverage(@AuthenticationPrincipal AppUser user, @PathVariable long id,
			@RequestHeader(name = RequestKey.HEADER, required = false) String key,
			@Valid @RequestBody ReasonedChange request) {
		return added.withdraw(user, id, request.version(), request.reason(),
				new RequestKey(user.id(), key, "POST /api/coverages/" + id + "/withdraw"));
	}

	@Operation(summary = "What a corrected start date would change (broker)")
	@PostMapping("/coverages/{id}/corrections/preview")
	CorrectionPreview previewDate(@AuthenticationPrincipal AppUser user, @PathVariable long id,
			@Valid @RequestBody DateChoice request) {
		return corrections.preview(user, policyOf(id), policy -> dates.workOut(policy, id, request.effectiveDate()));
	}

	@Operation(summary = "Correct the start date of an added coverage: reverse the latest charge, then charge "
			+ "again (broker)")
	@PostMapping("/coverages/{id}/corrections")
	PolicyPage correctDate(@AuthenticationPrincipal AppUser user, @PathVariable long id,
			@RequestHeader(name = RequestKey.HEADER, required = false) String key,
			@Valid @RequestBody NewDate request) {
		return corrections.correct(user, policyOf(id), request.version(), request.reason(),
				new RequestKey(user.id(), key, "POST /api/coverages/" + id + "/corrections"),
				policy -> dates.workOut(policy, id, request.effectiveDate()));
	}

	@Operation(summary = "What corrected sales, business type or limit would change (broker)")
	@PostMapping("/policies/{id}/price-corrections/preview")
	CorrectionPreview previewPrice(@AuthenticationPrincipal AppUser user, @PathVariable long id,
			@Valid @RequestBody PriceChoice request) {
		return corrections.preview(user, id, price(request.annualSales(), request.businessType(), request.limit()));
	}

	@Operation(summary = "Correct the sales, the business type or the limit (broker)")
	@PostMapping("/policies/{id}/price-corrections")
	PolicyPage correctPrice(@AuthenticationPrincipal AppUser user, @PathVariable long id,
			@RequestHeader(name = RequestKey.HEADER, required = false) String key,
			@Valid @RequestBody NewPrice request) {
		return corrections.correct(user, id, request.version(), request.reason(),
				new RequestKey(user.id(), key, "POST /api/policies/" + id + "/price-corrections"),
				price(request.annualSales(), request.businessType(), request.limit()));
	}

	private Function<Policy, Correction> price(String annualSales, BusinessType type, CoverageLimit limit) {
		BigDecimal sales = annualSales == null ? null : new BigDecimal(annualSales);
		return policy -> prices.workOut(policy, new PriceCorrections.Inputs(sales, type, limit));
	}

	private long policyOf(long coverageId) {
		return coverages.findPolicyId(coverageId).orElseThrow(ApiException::notFound);
	}

}
