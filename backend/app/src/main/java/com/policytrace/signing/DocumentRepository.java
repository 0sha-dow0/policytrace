package com.policytrace.signing;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface DocumentRepository extends JpaRepository<Document, Long> {

	/** @param signature null for a document that needs none */
	record WithSignature(Document document, Signature signature) {
	}

	@Query("""
			select new com.policytrace.signing.DocumentRepository$WithSignature(d, s)
			from Document d left join Signature s on s.documentId = d.id
			where d.policyId = :policyId
			order by d.id desc
			""")
	List<WithSignature> ofPolicy(long policyId);

}
