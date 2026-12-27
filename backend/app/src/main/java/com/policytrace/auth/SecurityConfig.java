package com.policytrace.auth;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfException;

import com.policytrace.AppProperties;
import com.policytrace.web.ApiError;
import com.policytrace.web.ApiErrorWriter;

@Configuration
class SecurityConfig {

	static final String SESSION_COOKIE = "PT_SESSION";

	private static final String STRIPE_WEBHOOK = "/api/webhooks/stripe";

	@Bean
	SecurityFilterChain apiSecurity(HttpSecurity http, ApiErrorWriter errors, AppProperties props,
			SecurityContextRepository contextRepository, DeletedLogins deletedLogins) throws Exception {
		// The browser reads XSRF-TOKEN and sends it back as the X-XSRF-TOKEN header on every change.
		// spa() loads the token on every request, so the browser always has the cookie.
		CookieCsrfTokenRepository csrfTokens = CookieCsrfTokenRepository.withHttpOnlyFalse();
		csrfTokens.setCookieCustomizer(cookie -> cookie.path("/").sameSite("Lax").secure(props.cookieSecure()));

		String broker = Role.BROKER.name();
		String policyholder = Role.POLICYHOLDER.name();
		http.csrf(csrf -> csrf.spa()
				.csrfTokenRepository(csrfTokens)
				// Stripe has no browser and no cookie. Its messages are checked by their signature.
				.ignoringRequestMatchers(STRIPE_WEBHOOK))
			.securityContext(context -> context.securityContextRepository(contextRepository))
			.addFilterAfter(deletedLogins.filter(), SecurityContextHolderFilter.class)
			.formLogin(AbstractHttpConfigurer::disable)
			.httpBasic(AbstractHttpConfigurer::disable)
			.requestCache(AbstractHttpConfigurer::disable)
			.authorizeHttpRequests(auth -> auth
				.requestMatchers("/error").permitAll()
				.requestMatchers(HttpMethod.POST, "/api/auth/login").permitAll()
				// Uptime pingers use HEAD.
				.requestMatchers(HttpMethod.GET, "/api/health", "/api/health/**").permitAll()
				.requestMatchers(HttpMethod.HEAD, "/api/health", "/api/health/**").permitAll()
				.requestMatchers(HttpMethod.POST, STRIPE_WEBHOOK).permitAll()
				.requestMatchers(HttpMethod.GET, "/api/docs", "/api/docs/**", "/api/swagger-ui/**").permitAll()
				.requestMatchers("/api/metrics", "/api/metrics/**", "/api/integration-events", "/api/reconciliation/**",
						"/api/demo/**")
				.hasRole(broker)
				.requestMatchers("/api/customers/**", "/api/quotes").hasRole(broker)
				.requestMatchers("/api/coverages/**", "/api/policies/*/coverages/**",
						"/api/policies/*/price-corrections/**", "/api/policies/*/cancellation/**",
						"/api/policies/*/credit-refund").hasRole(broker)
				.requestMatchers(HttpMethod.POST, "/api/policies", "/api/policies/*/withdraw",
						"/api/documents/*/paper-signature").hasRole(broker)
				// Only the customer says which card gets the money.
				.requestMatchers("/api/refunds/*/cards", "/api/refunds/*/confirm").hasRole(policyholder)
				// Nobody signs or pays for a customer.
				.requestMatchers(HttpMethod.POST, "/api/documents/*/sign", "/api/policies/*/payments")
				.hasRole(policyholder)
				.requestMatchers("/api/**").authenticated()
				.anyRequest().denyAll())
			.exceptionHandling(handling -> handling
				.authenticationEntryPoint((request, response, e) -> errors.write(response, 401,
						ApiError.forStatus(HttpStatus.UNAUTHORIZED)))
				.accessDeniedHandler((request, response, e) -> errors.write(response, 403, e instanceof CsrfException
						? ApiError.of("CSRF_TOKEN_INVALID", "Your security token is missing or expired. Please reload the page.")
						: ApiError.forStatus(HttpStatus.FORBIDDEN))))
			.logout(logout -> logout.logoutUrl("/api/auth/logout")
				.logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT))
				.deleteCookies(SESSION_COOKIE));
		return http.build();
	}

	@Bean
	SecurityContextRepository securityContextRepository() {
		return new HttpSessionSecurityContextRepository();
	}

	@Bean
	PasswordEncoder passwordEncoder() {
		return PasswordEncoderFactories.createDelegatingPasswordEncoder();
	}

	@Bean
	AuthenticationManager authenticationManager(UserDetailsService userDetailsService, PasswordEncoder encoder) {
		DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userDetailsService);
		provider.setPasswordEncoder(encoder);
		return new ProviderManager(provider);
	}

}
