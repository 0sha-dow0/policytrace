package com.policytrace.signing;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface SignatureRepository extends JpaRepository<Signature, Long> {

	Optional<Signature> findByDocumentId(long documentId);

	@Query("select s from Signature s join Document d on d.id = s.documentId where d.policyId = :policyId")
	List<Signature> ofPolicy(long policyId);

	@Query("select s from Signature s join Document d on d.id = s.documentId where d.coverageId = :coverageId")
	List<Signature> ofCoverage(long coverageId);

}
