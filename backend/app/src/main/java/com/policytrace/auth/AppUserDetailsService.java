package com.policytrace.auth;

import java.util.List;
import java.util.Locale;

import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service
class AppUserDetailsService implements UserDetailsService {

	private final UserAccountRepository users;

	AppUserDetailsService(UserAccountRepository users) {
		this.users = users;
	}

	@Override
	public UserDetails loadUserByUsername(String email) {
		UserAccount account = users.findByEmail(normalize(email))
			.orElseThrow(() -> new UsernameNotFoundException("No such user"));
		return User.withUsername(account.getEmail())
			.password(account.getPasswordHash())
			.authorities(List.of(new SimpleGrantedAuthority(account.getRole().authority())))
			.build();
	}

	static String normalize(String email) {
		return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
	}

}
