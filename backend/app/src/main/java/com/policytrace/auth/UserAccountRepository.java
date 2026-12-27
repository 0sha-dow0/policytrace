package com.policytrace.auth;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface UserAccountRepository extends JpaRepository<UserAccount, Long> {

	Optional<UserAccount> findByEmail(String email);

	Optional<UserAccount> findFirstByRoleOrderById(Role role);

	/** The login of a customer. Each customer has one. */
	Optional<UserAccount> findFirstByCustomerIdOrderById(long customerId);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update UserAccount u set u.passwordHash = :hash where u.role = POLICYHOLDER and u.passwordHash <> :hash")
	void setPasswordOfEveryPolicyholder(String hash);

}
