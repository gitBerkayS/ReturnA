package com.returna.oraclepossim.model.exposure;

import com.returna.oraclepossim.model.transaction.RetailTransaction;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Snapshot of a stop-loss hold. Manager approval does not delete it: the automatic ceiling
 * decision stays on the record after the refund settles.
 */
@Entity
@Table(
        name = "financial_enforcements",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_financial_enforcement_return", columnNames = "return_transaction_id")
)
public class FinancialEnforcement {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "return_transaction_id", nullable = false, unique = true)
    private RetailTransaction returnTransaction;

    @Column(nullable = false, length = 32)
    private String code;

    @Column(nullable = false, length = 64)
    private String policyVersion;

    @Column(nullable = false)
    private Instant evaluatedAt;

    @Column(nullable = false, length = 8)
    private String currency;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    private Long customerId;

    @Column(precision = 19, scale = 2)
    private BigDecimal customerExposure;

    @Column(precision = 19, scale = 2)
    private BigDecimal customerLimit;

    private Boolean customerExceeded;

    private Instant customerWindowStart;

    private Instant customerWindowEnd;

    private Boolean customerWindowEndInclusive;

    @Column(nullable = false)
    private Long employeeId;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal employeeExposure;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal employeeLimit;

    @Column(nullable = false)
    private boolean employeeExceeded;

    @Column(nullable = false)
    private Instant employeeWindowStart;

    @Column(nullable = false)
    private Instant employeeWindowEnd;

    @Column(nullable = false)
    private boolean employeeWindowEndInclusive;

    protected FinancialEnforcement() {
    }

    public FinancialEnforcement(RetailTransaction returnTransaction) {
        this.returnTransaction = returnTransaction;
    }

    public Long getId() {
        return id;
    }

    public RetailTransaction getReturnTransaction() {
        return returnTransaction;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getPolicyVersion() {
        return policyVersion;
    }

    public void setPolicyVersion(String policyVersion) {
        this.policyVersion = policyVersion;
    }

    public Instant getEvaluatedAt() {
        return evaluatedAt;
    }

    public void setEvaluatedAt(Instant evaluatedAt) {
        this.evaluatedAt = evaluatedAt;
    }

    public String getCurrency() {
        return currency;
    }

    public void setCurrency(String currency) {
        this.currency = currency;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }

    public Long getCustomerId() {
        return customerId;
    }

    public void setCustomerId(Long customerId) {
        this.customerId = customerId;
    }

    public BigDecimal getCustomerExposure() {
        return customerExposure;
    }

    public void setCustomerExposure(BigDecimal customerExposure) {
        this.customerExposure = customerExposure;
    }

    public BigDecimal getCustomerLimit() {
        return customerLimit;
    }

    public void setCustomerLimit(BigDecimal customerLimit) {
        this.customerLimit = customerLimit;
    }

    public Boolean getCustomerExceeded() {
        return customerExceeded;
    }

    public void setCustomerExceeded(Boolean customerExceeded) {
        this.customerExceeded = customerExceeded;
    }

    public Instant getCustomerWindowStart() {
        return customerWindowStart;
    }

    public void setCustomerWindowStart(Instant customerWindowStart) {
        this.customerWindowStart = customerWindowStart;
    }

    public Instant getCustomerWindowEnd() {
        return customerWindowEnd;
    }

    public void setCustomerWindowEnd(Instant customerWindowEnd) {
        this.customerWindowEnd = customerWindowEnd;
    }

    public Boolean getCustomerWindowEndInclusive() {
        return customerWindowEndInclusive;
    }

    public void setCustomerWindowEndInclusive(Boolean customerWindowEndInclusive) {
        this.customerWindowEndInclusive = customerWindowEndInclusive;
    }

    public Long getEmployeeId() {
        return employeeId;
    }

    public void setEmployeeId(Long employeeId) {
        this.employeeId = employeeId;
    }

    public BigDecimal getEmployeeExposure() {
        return employeeExposure;
    }

    public void setEmployeeExposure(BigDecimal employeeExposure) {
        this.employeeExposure = employeeExposure;
    }

    public BigDecimal getEmployeeLimit() {
        return employeeLimit;
    }

    public void setEmployeeLimit(BigDecimal employeeLimit) {
        this.employeeLimit = employeeLimit;
    }

    public boolean isEmployeeExceeded() {
        return employeeExceeded;
    }

    public void setEmployeeExceeded(boolean employeeExceeded) {
        this.employeeExceeded = employeeExceeded;
    }

    public Instant getEmployeeWindowStart() {
        return employeeWindowStart;
    }

    public void setEmployeeWindowStart(Instant employeeWindowStart) {
        this.employeeWindowStart = employeeWindowStart;
    }

    public Instant getEmployeeWindowEnd() {
        return employeeWindowEnd;
    }

    public void setEmployeeWindowEnd(Instant employeeWindowEnd) {
        this.employeeWindowEnd = employeeWindowEnd;
    }

    public boolean isEmployeeWindowEndInclusive() {
        return employeeWindowEndInclusive;
    }

    public void setEmployeeWindowEndInclusive(boolean employeeWindowEndInclusive) {
        this.employeeWindowEndInclusive = employeeWindowEndInclusive;
    }
}
