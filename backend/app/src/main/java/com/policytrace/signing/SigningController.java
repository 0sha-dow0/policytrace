package com.policytrace.signing;

import jakarta.validation.Valid;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.policytrace.auth.AppUser;
import com.policytrace.policy.PolicyPage;
import com.policytrace.web.ReasonedChange;
import com.policytrace.web.RequestKey;

@Tag(name = "Signing")
@RestController
@RequestMapping("/api/documents/{id}")
class SigningController {

	private final SigningService signing;

	SigningController(SigningService signing) {
		this.signing = signing;
	}

	@Operation(summary = "Get a DocuSign link for a document (policyholder)")
	@PostMapping("/sign")
	SigningService.Link sign(@AuthenticationPrincipal AppUser user, @PathVariable long id) {
		return signing.start(user, id);
	}

	@Operation(summary = "Ask DocuSign whether a document is signed")
	@PostMapping("/refresh-signature")
	SigningService.Result refresh(@AuthenticationPrincipal AppUser user, @PathVariable long id) {
		return signing.refresh(user, id);
	}

	@Operation(summary = "Record a paper signature. Simulated (broker)")
	@PostMapping("/paper-signature")
	PolicyPage signedOnPaper(@AuthenticationPrincipal AppUser user, @PathVariable long id,
			@RequestHeader(name = RequestKey.HEADER, required = false) String key,
			@Valid @RequestBody ReasonedChange request) {
		return signing.signedOnPaper(user, id, request.version(), request.reason(),
				new RequestKey(user.id(), key, "POST /api/documents/" + id + "/paper-signature"));
	}

}
