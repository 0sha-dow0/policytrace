package com.policytrace.policy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.stream.Stream;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import org.springframework.http.HttpStatus;

import com.policytrace.customer.Customer;
import com.policytrace.pricing.BasePremium;
import com.policytrace.pricing.BusinessType;
import com.policytrace.pricing.CancelledBy;
import com.policytrace.pricing.CoverageLimit;
import com.policytrace.pricing.Term;
import com.policytrace.web.ApiException;

/** One year of insurance. The price and its inputs are copied here once, so later rate changes never matter. */
@Entity
@Table(name = "policies")
public class Policy {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, unique = true)
	private String number;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "customer_id")
	private Customer customer;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private PolicyStatus status;

	@Column(nullable = false)
	private LocalDate startDate;

	@Column(nullable = false)
	private LocalDate endDate;

	@Column(nullable = false, precision = 12, scale = 2)
	private BigDecimal limitAmount;

	@Column(nullable = false, precision = 12, scale = 2)
	private BigDecimal baseAnnualPrice;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private BusinessType businessType;

	@Column(nullable = false, precision = 12, scale = 2)
	private BigDecimal annualSales;

	@Column(nullable = false, precision = 12, scale = 2)
	private BigDecimal ratePerThousand;

	@Column(nullable = false)
	private BigDecimal limitFactor;

	/** Only on a cancelled policy. */
	private LocalDate cancelledOn;

	@Enumerated(EnumType.STRING)
	private CancelledBy cancelledBy;

	/** Goes up by itself with every change to this row. See {@link Policies#newVersion} for all other changes. */
	@Version
	@Column(nullable = false)
	private long version;

	protected Policy() {
	}

	Policy(String number, Customer customer, Term term, CoverageLimit limit, BasePremium base) {
		this.number = number;
		this.customer = customer;
		this.status = PolicyStatus.AWAITING_SIGNATURE;
		this.startDate = term.start();
		this.endDate = term.end();
		this.limitAmount = limit.amount();
		this.baseAnnualPrice = base.yearlyPrice();
		this.businessType = customer.getBusinessType();
		this.annualSales = base.annualSales();
		this.ratePerThousand = base.ratePerThousand();
		this.limitFactor = base.limitFactor();
	}

	/** @param seen the version the person was looking at */
	public void checkVersion(long seen) {
		if (seen != version) {
			throw new ApiException(HttpStatus.CONFLICT, "POLICY_CHANGED",
					"This policy changed since you opened it. Please reload.");
		}
	}

	public void signed() {
		status = PolicyStatus.AWAITING_PAYMENT;
	}

	/** Only the first payment changes the status. Later ones are for changes to an active policy. */
	public void paid() {
		if (status == PolicyStatus.AWAITING_PAYMENT) {
			status = PolicyStatus.ACTIVE;
		}
	}

	/** @throws ApiException when a coverage cannot start on this day */
	void checkInTerm(LocalDate date) {
		if (!term().covers(date)) {
			throw ApiException.invalid("effectiveDate", "Choose a date from " + Wording.date(startDate) + " to "
					+ Wording.date(endDate.minusDays(1)) + ".");
		}
	}

	/** The broker corrected the sales, the business type or the limit. */
	void correctPrice(BasePremium base, BusinessType type, CoverageLimit limit) {
		annualSales = base.annualSales();
		ratePerThousand = base.ratePerThousand();
		limitFactor = base.limitFactor();
		baseAnnualPrice = base.yearlyPrice();
		businessType = type;
		limitAmount = limit.amount();
	}

	void withdraw() {
		status = PolicyStatus.WITHDRAWN;
	}

	public void cancel(LocalDate on, CancelledBy by) {
		status = PolicyStatus.CANCELLED;
		cancelledOn = on;
		cancelledBy = by;
	}

	public Long getId() {
		return id;
	}

	public String getNumber() {
		return number;
	}

	/** For the document and for Stripe's page. */
	public String title() {
		return "General liability policy " + number;
	}

	public Customer getCustomer() {
		return customer;
	}

	/** As saved. For people, use {@link #statusOn}. */
	public PolicyStatus getStatus() {
		return status;
	}

	/** An active policy expires by itself on its end date. Nothing is saved for that. */
	public PolicyStatus statusOn(LocalDate today) {
		return status == PolicyStatus.ACTIVE && !endDate.isAfter(today) ? PolicyStatus.EXPIRED : status;
	}

	public LocalDate getStartDate() {
		return startDate;
	}

	public LocalDate getEndDate() {
		return endDate;
	}

	public Term term() {
		return new Term(startDate, endDate);
	}

	/** Calculated again from the saved inputs, for the formula people see. */
	BasePremium basePremium() {
		return BasePremium.of(annualSales, ratePerThousand, limitFactor);
	}

	public BigDecimal getLimitAmount() {
		return limitAmount;
	}

	CoverageLimit limit() {
		return Stream.of(CoverageLimit.values())
			.filter(limit -> limit.amount().compareTo(limitAmount) == 0)
			.findFirst()
			.orElseThrow();
	}

	public BusinessType getBusinessType() {
		return businessType;
	}

	/** Null as long as the policy is not cancelled. */
	public LocalDate getCancelledOn() {
		return cancelledOn;
	}

	public CancelledBy getCancelledBy() {
		return cancelledBy;
	}

	public long getVersion() {
		return version;
	}

}
