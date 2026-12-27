package com.policytrace.refund;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface RefundPartRepository extends JpaRepository<RefundPart, Long> {

	List<RefundPart> findByRefundIdOrderById(long refundId);

	List<RefundPart> findByRefundIdInOrderById(Collection<Long> refundIds);

	/** What went back or is on its way, of all refunds of a policy. */
	@Query("""
			select p from RefundPart p join Refund r on r.id = p.refundId
			where r.policyId = :policyId and p.status <> FAILED
			""")
	List<RefundPart> findNotFailed(long policyId);

	/** Reads only the number, so the part itself is still read after the lock. */
	@Query("select r.policyId from RefundPart p join Refund r on r.id = p.refundId where p.id = :id")
	Optional<Long> findPolicyId(long id);

}
