package com.policytrace;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;

import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * Login and CSRF for MockMvc, done the way a browser does them.
 *
 * <p>Do not use Spring Security's test helpers csrf() and user() instead. They replace parts of the running
 * security filters, so every later test that shares the app talks to a changed app. With csrf(), real
 * requests no longer get the XSRF-TOKEN cookie. The library that has them is left out of pom.xml.
 */
public final class RealLogin {

	private RealLogin() {
	}

	/** Sends the XSRF-TOKEN cookie and the matching header. */
	public static RequestPostProcessor csrfCookie() {
		return request -> {
			request.setCookies(new Cookie("XSRF-TOKEN", "test-token"));
			request.addHeader("X-XSRF-TOKEN", "test-token");
			return request;
		};
	}

	public static MockHttpServletRequestBuilder loginRequest(String email, String password) {
		return post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
			.content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}");
	}

	public static MockHttpSession login(MockMvc mvc, String email, String password) throws Exception {
		return (MockHttpSession) mvc.perform(loginRequest(email, password).with(csrfCookie()))
			.andExpect(status().isOk())
			.andReturn()
			.getRequest()
			.getSession(false);
	}

}
