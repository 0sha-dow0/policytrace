package com.policytrace.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.policytrace.AppProperties;
import com.policytrace.customer.Customer;
import com.policytrace.customer.CustomerRepository;
import com.policytrace.web.ApiException;

@Tag(name = "Login")
@RestController
@RequestMapping("/api/auth")
class AuthController {

	record LoginRequest(@NotBlank(message = "Enter your email.") @Email(message = "Enter a valid email.") String email,
			@NotBlank(message = "Enter your password.") String password) {

		LoginRequest {
			email = email == null ? null : email.trim();
		}

		/** Spring logs request bodies at debug level. This keeps the password out. */
		@Override
		public String toString() {
			return "LoginRequest[email=" + email + "]";
		}
	}

	record MeResponse(long id, String email, Role role, Long customerId, String customerName, boolean demoMode) {
	}

	private final AuthenticationManager authenticationManager;

	private final SecurityContextRepository contextRepository;

	private final UserAccountRepository users;

	private final CustomerRepository customers;

	private final boolean demoMode;

	private final SecurityContextHolderStrategy contextHolder = SecurityContextHolder.getContextHolderStrategy();

	AuthController(AuthenticationManager authenticationManager, SecurityContextRepository contextRepository,
			UserAccountRepository users, CustomerRepository customers, AppProperties props) {
		this.authenticationManager = authenticationManager;
		this.contextRepository = contextRepository;
		this.users = users;
		this.customers = customers;
		this.demoMode = props.demo().enabled();
	}

	@Operation(summary = "Log in with email and password. The answer sets the session cookie")
	@PostMapping("/login")
	MeResponse login(@Valid @RequestBody LoginRequest body, HttpServletRequest request,
			HttpServletResponse response) {
		String email = AppUserDetailsService.normalize(body.email());
		Authentication result;
		try {
			result = authenticationManager
				.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(email, body.password()));
		}
		catch (BadCredentialsException e) {
			// Any other failure, such as the database being down, is our fault and must not blame the password.
			throw new ApiException(HttpStatus.UNAUTHORIZED, "BAD_CREDENTIALS", "Email or password is incorrect.");
		}

		AppUser user = AppUser.from(users.findByEmail(email).orElseThrow());
		MeResponse me = describe(user);

		// A new session id on login, so a session id set before login cannot be reused.
		if (request.getSession(false) != null) {
			request.changeSessionId();
		}
		SecurityContext context = contextHolder.createEmptyContext();
		context.setAuthentication(
				UsernamePasswordAuthenticationToken.authenticated(user, null, result.getAuthorities()));
		contextHolder.setContext(context);
		contextRepository.saveContext(context, request, response);
		return me;
	}

	/** From the database, because the broker can correct the email while the customer is logged in. */
	@Operation(summary = "Who is logged in")
	@GetMapping("/me")
	MeResponse me(@AuthenticationPrincipal AppUser user) {
		return describe(AppUser.from(users.findById(user.id()).orElseThrow()));
	}

	private MeResponse describe(AppUser user) {
		String customerName = user.customerId() == null ? null
				: customers.findById(user.customerId()).map(Customer::getBusinessName).orElse(null);
		return new MeResponse(user.id(), user.email(), user.role(), user.customerId(), customerName, demoMode);
	}

}
