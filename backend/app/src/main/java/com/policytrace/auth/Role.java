package com.policytrace.auth;

public enum Role {

	BROKER, POLICYHOLDER;

	public String authority() {
		return "ROLE_" + name();
	}

}
