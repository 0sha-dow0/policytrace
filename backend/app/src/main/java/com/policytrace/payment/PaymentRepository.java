package com.policytrace.payment;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

	List<Payment> findByPolicyIdOrderByIdDesc(long policyId);

	/** The database allows only one. */
	@Query("select p from Payment p where p.policyId = :policyId and p.status = PENDING")
	Optional<Payment> findPending(long policyId);

	/** The money that arrived, oldest first. */
	@Query("select p from Payment p where p.policyId = :policyId and p.status = SUCCEEDED order by p.id")
	List<Payment> findSuccessful(long policyId);

	/** Reads only the number, so the payment itself is still read after the lock. */
	@Query("select p.policyId from Payment p where p.id = :id")
	Optional<Long> findPolicyId(long id);

	/** The payment a page was opened for. Rows for declined cards have the same page, but came later. */
	Optional<Payment> findFirstByStripeSessionIdOrderById(String sessionId);

	boolean existsByPolicyIdAndStatus(long policyId, PaymentStatus status);

}
