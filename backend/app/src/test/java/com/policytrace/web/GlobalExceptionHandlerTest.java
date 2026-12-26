package com.policytrace.web;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

import org.junit.jupiter.api.Test;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Error cases that no Milestone 1 endpoint can trigger yet, tried on a small made-up controller. */
class GlobalExceptionHandlerTest {

	record Name(@NotBlank(message = "Enter a name.") String name) {
	}

	@RestController
	static class Probe {

		@GetMapping("/number")
		int number(@RequestParam int value) {
			return value;
		}

		@PostMapping("/name")
		String name(@NotBlank(message = "Send a key.") @RequestHeader("Idempotency-Key") String key,
				@Valid @RequestBody Name body) {
			return body.name();
		}

		@GetMapping("/conflict")
		String conflict() {
			throw new ApiException(HttpStatus.CONFLICT, "CONFLICT", "This changed since you opened it.");
		}

		@GetMapping("/denied")
		String denied() {
			throw new AccessDeniedException("no");
		}

		@GetMapping("/broken")
		String broken() {
			throw new IllegalStateException("internal detail");
		}

	}

	final MockMvc mvc = MockMvcBuilders.standaloneSetup(new Probe())
		.setControllerAdvice(new GlobalExceptionHandler())
		.build();

	@Test
	void aMissingParameterIs400() throws Exception {
		mvc.perform(get("/number")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("BAD_REQUEST"));
	}

	@Test
	void aParameterOfTheWrongTypeIs400() throws Exception {
		mvc.perform(get("/number?value=abc"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"));
	}

	@Test
	void rulesOnHeadersAndBodyAreReportedTogether() throws Exception {
		mvc.perform(post("/name").header("Idempotency-Key", " ")
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"name\":\"\"}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
			.andExpect(jsonPath("$.fields.key").value("Send a key."))
			.andExpect(jsonPath("$.fields.name").value("Enter a name."));
	}

	@Test
	void ourOwnErrorsKeepTheirStatusAndCode() throws Exception {
		mvc.perform(get("/conflict"))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("CONFLICT"))
			.andExpect(jsonPath("$.message").value("This changed since you opened it."));
	}

	@Test
	void deniedAccessIsLeftToSpringSecurity() {
		assertThatThrownBy(() -> mvc.perform(get("/denied"))).hasRootCauseInstanceOf(AccessDeniedException.class);
	}

	@Test
	void anUnexpectedErrorShowsNoDetails() throws Exception {
		mvc.perform(get("/broken"))
			.andExpect(status().isInternalServerError())
			.andExpect(content().json("""
					{ "code": "INTERNAL_ERROR", "fields": {},
					  "message": "Something went wrong on our side. Please try again." }
					"""));
	}

}
