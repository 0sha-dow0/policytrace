package com.policytrace.auth;

import java.io.Serializable;

/** The signed-in person, kept in the session. Holds no password data. */
public record AppUser(long id, String email, Role role, Long customerId) implements Serializable {

	public boolean isBroker() {
		return role == Role.BROKER;
	}

	static AppUser from(UserAccount account) {
		return new AppUser(account.getId(), account.getEmail(), account.getRole(), account.getCustomerId());
	}

}
