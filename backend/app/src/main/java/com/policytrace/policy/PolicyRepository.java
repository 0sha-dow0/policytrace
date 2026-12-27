package com.policytrace.policy;

import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

interface PolicyRepository extends JpaRepository<Policy, Long> {

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select p from Policy p where p.id = :id")
	Optional<Policy> lockById(long id);

	/** Always in the same order, so two of these cannot block each other. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select p from Policy p where p.customer.id = :customerId order by p.id")
	List<Policy> lockAllOfCustomer(long customerId);

	@Query("select p from Policy p join fetch p.customer where p.id = :id")
	Optional<Policy> findWithCustomer(long id);

	@Query("select p from Policy p join fetch p.customer order by p.id desc")
	List<Policy> findAllWithCustomer();

	@Query("select p from Policy p join fetch p.customer c where c.id = :customerId order by p.id desc")
	List<Policy> findOfCustomer(long customerId);

	@Query(value = "select 'GL-' || nextval('policytrace.policy_numbers')", nativeQuery = true)
	String nextNumber();

}
