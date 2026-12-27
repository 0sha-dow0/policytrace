package com.policytrace.refund;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface RefundRepository extends JpaRepository<Refund, Long> {

	List<Refund> findByPolicyIdOrderByIdDesc(long policyId);

	/** The database allows only one. */
	@Query("select r from Refund r where r.policyId = :policyId and r.status in (WAITING_FOR_CARD, PROCESSING)")
	Optional<Refund> findOpen(long policyId);

	/** Reads only the number, so the refund itself is still read after the lock. */
	@Query("select r.policyId from Refund r where r.id = :id")
	Optional<Long> findPolicyId(long id);

}
