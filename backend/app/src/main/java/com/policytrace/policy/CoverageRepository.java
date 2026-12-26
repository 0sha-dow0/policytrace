package com.policytrace.policy;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface CoverageRepository extends JpaRepository<Coverage, Long> {

	record WithVersion(Coverage coverage, CoverageVersion version) {
	}

	/** In the order they were added, so the general liability cover comes first. */
	List<Coverage> findByPolicyIdOrderById(long policyId);

	/** Every version of every coverage. The last one of a coverage is the one that counts. */
	@Query("""
			select new com.policytrace.policy.CoverageRepository$WithVersion(c, v)
			from Coverage c join CoverageVersion v on v.coverageId = c.id
			where c.policyId = :policyId
			order by c.id, v.id
			""")
	List<WithVersion> versions(long policyId);

}
