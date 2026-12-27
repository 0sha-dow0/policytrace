package com.policytrace.customer;

import java.math.BigDecimal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.DynamicUpdate;

import com.policytrace.pricing.BusinessType;

@Entity
@Table(name = "customers")
// Two corrections can save the same customer at once, one the name and one the sales. Each writes only its own.
@DynamicUpdate
public class Customer {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false)
	private String businessName;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private BusinessType businessType;

	@Column(nullable = false, precision = 12, scale = 2)
	private BigDecimal annualSales;

	@Column(nullable = false)
	private String contactEmail;

	protected Customer() {
	}

	public Customer(String businessName, BusinessType businessType, BigDecimal annualSales, String contactEmail) {
		this.businessName = businessName;
		this.businessType = businessType;
		this.annualSales = annualSales;
		this.contactEmail = contactEmail;
	}

	/** From a price correction of a policy, so the next policy starts right. */
	public void correctPriceInputs(BigDecimal annualSales, BusinessType businessType) {
		this.annualSales = annualSales;
		this.businessType = businessType;
	}

	void correct(String businessName, String contactEmail) {
		this.businessName = businessName;
		this.contactEmail = contactEmail;
	}

	public Long getId() {
		return id;
	}

	public String getBusinessName() {
		return businessName;
	}

	public BusinessType getBusinessType() {
		return businessType;
	}

	public BigDecimal getAnnualSales() {
		return annualSales;
	}

	public String getContactEmail() {
		return contactEmail;
	}

}
