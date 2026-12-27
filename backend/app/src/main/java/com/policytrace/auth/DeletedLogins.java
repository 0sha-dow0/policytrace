package com.policytrace.auth;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Logs out policyholders whose login the demo reset has deleted. Remembered in memory, because the sessions are only
 * there too.
 */
@Component
public class DeletedLogins {

	/** Ids are never used again, so every policyholder up to this one is gone. */
	private volatile long lastDeleted;

	/** @param userId the highest one that was deleted */
	public void upTo(long userId) {
		lastDeleted = userId;
	}

	private boolean contains(AppUser user) {
		return !user.isBroker() && user.id() <= lastDeleted;
	}

	/** Not a bean, or it would also run outside Spring Security. */
	OncePerRequestFilter filter() {
		return new OncePerRequestFilter() {

			@Override
			protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
					throws ServletException, IOException {
				Authentication login = SecurityContextHolder.getContext().getAuthentication();
				if (login != null && login.getPrincipal() instanceof AppUser user && contains(user)) {
					request.getSession().invalidate();
					SecurityContextHolder.clearContext();
				}
				chain.doFilter(request, response);
			}

		};
	}

}
