package com.returna.oraclepossim.model.decision;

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
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * The settlement decision for one return. Scores, limits, and policy versions are copied here
 * so a later configuration change does not rewrite the explanation of this outcome.
 * Manager approval does not delete the row.
 */
@Entity
@Table(
        name = "refund_decisions",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_refund_decision_return", columnNames = "return_transaction_id")
)
public class RefundDecision {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "return_transaction_id", nullable = false, unique = true)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private RetailTransaction returnTransaction;

    @Column(nullable = false, length = 32)
    private String outcome;

    @Column(name = "governing_reason", nullable = false, length = 64)
    private String governingReason;

    @Column(name = "reason_codes", nullable = false, length = 1000)
    private String reasonCodes;

    @Column(nullable = false, length = 16)
    private String mode;

    @Column(name = "behaviour_applied", nullable = false)
    private boolean behaviourApplied;

    @Column(name = "behaviour_recommendation", length = 40)
    private String behaviourRecommendation;

    @Column(name = "transaction_score")
    private Integer transactionScore;

    @Column(name = "customer_score")
    private Integer customerScore;

    @Column(name = "employee_score")
    private Integer employeeScore;

    @Column(name = "behaviour_policy_version", nullable = false, length = 128)
    private String behaviourPolicyVersion;

    @Column(name = "exposure_policy_version", nullable = false, length = 128)
    private String exposurePolicyVersion;

    @Column(name = "authorization_policy_version", length = 128)
    private String authorizationPolicyVersion;

    @Column(name = "route_name", nullable = false, length = 64)
    private String routeName;

    @Column(name = "elevated_at", nullable = false)
    private int elevatedAt;

    @Column(name = "manager_at", nullable = false)
    private int managerAt;

    @Column(name = "high_priority_at", nullable = false)
    private int highPriorityAt;

    @Column(name = "manager_review_required", nullable = false)
    private boolean managerReviewRequired;

    @Column(name = "review_priority", length = 16)
    private String reviewPriority;

    @Column(name = "decided_at", nullable = false)
    private Instant decidedAt;

    @Column(nullable = false, length = 8)
    private String currency;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "exposure_exceeded", nullable = false)
    private boolean exposureExceeded;

    @Column(name = "customer_id")
    private Long customerId;

    @Column(name = "customer_exposure", precision = 19, scale = 2)
    private BigDecimal customerExposure;

    @Column(name = "customer_limit", precision = 19, scale = 2)
    private BigDecimal customerLimit;

    @Column(name = "customer_exceeded")
    private Boolean customerExceeded;

    @Column(name = "customer_window_start")
    private Instant customerWindowStart;

    @Column(name = "customer_window_end")
    private Instant customerWindowEnd;

    @Column(name = "customer_window_end_inclusive")
    private Boolean customerWindowEndInclusive;

    @Column(name = "employee_id", nullable = false)
    private long employeeId;

    @Column(name = "employee_exposure", nullable = false, precision = 19, scale = 2)
    private BigDecimal employeeExposure;

    @Column(name = "employee_limit", nullable = false, precision = 19, scale = 2)
    private BigDecimal employeeLimit;

    @Column(name = "employee_exceeded", nullable = false)
    private boolean employeeExceeded;

    @Column(name = "employee_window_start", nullable = false)
    private Instant employeeWindowStart;

    @Column(name = "employee_window_end", nullable = false)
    private Instant employeeWindowEnd;

    @Column(name = "employee_window_end_inclusive", nullable = false)
    private boolean employeeWindowEndInclusive;

    protected RefundDecision() {
    }

    public RefundDecision(RetailTransaction returnTransaction) {
        this.returnTransaction = returnTransaction;
    }

    public Long getId() {
        return id;
    }

    public RetailTransaction getReturnTransaction() {
        return returnTransaction;
    }

    public String getOutcome() {
        return outcome;
    }

    public void setOutcome(String outcome) {
        this.outcome = outcome;
    }

    public String getGoverningReason() {
        return governingReason;
    }

    public void setGoverningReason(String governingReason) {
        this.governingReason = governingReason;
    }

    public String getReasonCodes() {
        return reasonCodes;
    }

    public void setReasonCodes(String reasonCodes) {
        this.reasonCodes = reasonCodes;
    }

    public String getMode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
    }

    public boolean isBehaviourApplied() {
        return behaviourApplied;
    }

    public void setBehaviourApplied(boolean behaviourApplied) {
        this.behaviourApplied = behaviourApplied;
    }

    public String getBehaviourRecommendation() {
        return behaviourRecommendation;
    }

    public void setBehaviourRecommendation(String behaviourRecommendation) {
        this.behaviourRecommendation = behaviourRecommendation;
    }

    public Integer getTransactionScore() {
        return transactionScore;
    }

    public void setTransactionScore(Integer transactionScore) {
        this.transactionScore = transactionScore;
    }

    public Integer getCustomerScore() {
        return customerScore;
    }

    public void setCustomerScore(Integer customerScore) {
        this.customerScore = customerScore;
    }

    public Integer getEmployeeScore() {
        return employeeScore;
    }

    public void setEmployeeScore(Integer employeeScore) {
        this.employeeScore = employeeScore;
    }

    public String getBehaviourPolicyVersion() {
        return behaviourPolicyVersion;
    }

    public void setBehaviourPolicyVersion(String behaviourPolicyVersion) {
        this.behaviourPolicyVersion = behaviourPolicyVersion;
    }

    public String getExposurePolicyVersion() {
        return exposurePolicyVersion;
    }

    public void setExposurePolicyVersion(String exposurePolicyVersion) {
        this.exposurePolicyVersion = exposurePolicyVersion;
    }

    public String getAuthorizationPolicyVersion() {
        return authorizationPolicyVersion;
    }

    public void setAuthorizationPolicyVersion(String authorizationPolicyVersion) {
        this.authorizationPolicyVersion = authorizationPolicyVersion;
    }

    public String getRouteName() {
        return routeName;
    }

    public void setRouteName(String routeName) {
        this.routeName = routeName;
    }

    public int getElevatedAt() {
        return elevatedAt;
    }

    public void setElevatedAt(int elevatedAt) {
        this.elevatedAt = elevatedAt;
    }

    public int getManagerAt() {
        return managerAt;
    }

    public void setManagerAt(int managerAt) {
        this.managerAt = managerAt;
    }

    public int getHighPriorityAt() {
        return highPriorityAt;
    }

    public void setHighPriorityAt(int highPriorityAt) {
        this.highPriorityAt = highPriorityAt;
    }

    public boolean isManagerReviewRequired() {
        return managerReviewRequired;
    }

    public void setManagerReviewRequired(boolean managerReviewRequired) {
        this.managerReviewRequired = managerReviewRequired;
    }

    public String getReviewPriority() {
        return reviewPriority;
    }

    public void setReviewPriority(String reviewPriority) {
        this.reviewPriority = reviewPriority;
    }

    public Instant getDecidedAt() {
        return decidedAt;
    }

    public void setDecidedAt(Instant decidedAt) {
        this.decidedAt = decidedAt;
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

    public boolean isExposureExceeded() {
        return exposureExceeded;
    }

    public void setExposureExceeded(boolean exposureExceeded) {
        this.exposureExceeded = exposureExceeded;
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

    public long getEmployeeId() {
        return employeeId;
    }

    public void setEmployeeId(long employeeId) {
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
