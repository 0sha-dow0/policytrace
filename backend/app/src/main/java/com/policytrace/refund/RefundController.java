package com.policytrace.refund;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.policytrace.auth.AppUser;
import com.policytrace.policy.PolicyPage;
import com.policytrace.web.RequestKey;

/** Who may call what is in SecurityConfig. */
@Tag(name = "Refunds")
@RestController
@RequestMapping("/api")
class RefundController {

	record CreditRefund(@NotNull(message = "The policy version is missing.") Long version) {
	}

	private final RefundService refunds;

	RefundController(RefundService refunds) {
		this.refunds = refunds;
	}

	@Operation(summary = "Give an open credit back now (broker)")
	@PostMapping("/policies/{id}/credit-refund")
	PolicyPage approveCredit(@AuthenticationPrincipal AppUser user, @PathVariable long id,
			@RequestHeader(name = RequestKey.HEADER, required = false) String key,
			@Valid @RequestBody CreditRefund request) {
		return refunds.approveCredit(user, id, request.version(),
				new RequestKey(user.id(), key, "POST /api/policies/" + id + "/credit-refund"));
	}

	@Operation(summary = "One refund. While it is under way, Stripe is asked first")
	@GetMapping("/refunds/{id}")
	RefundViews.View refund(@AuthenticationPrincipal AppUser user, @PathVariable long id) {
		return refunds.view(user, id);
	}

	@Operation(summary = "The cards the money can go back to (policyholder)")
	@GetMapping("/refunds/{id}/cards")
	RefundCards.View cards(@AuthenticationPrincipal AppUser user, @PathVariable long id) {
		return refunds.cards(user, id);
	}

	@Operation(summary = "Choose the card, which sends the money (policyholder)")
	@PostMapping("/refunds/{id}/confirm")
	RefundViews.View confirm(@AuthenticationPrincipal AppUser user, @PathVariable long id,
			@RequestHeader(name = RequestKey.HEADER, required = false) String key,
			@RequestBody RefundChoice choice) {
		return refunds.confirm(user, id, choice,
				new RequestKey(user.id(), key, "POST /api/refunds/" + id + "/confirm"));
	}

	@Operation(summary = "Send the parts that failed again")
	@PostMapping("/refunds/{id}/retry")
	RefundViews.View retry(@AuthenticationPrincipal AppUser user, @PathVariable long id,
			@RequestHeader(name = RequestKey.HEADER, required = false) String key) {
		return refunds.retry(user, id, new RequestKey(user.id(), key, "POST /api/refunds/" + id + "/retry"));
	}

}
