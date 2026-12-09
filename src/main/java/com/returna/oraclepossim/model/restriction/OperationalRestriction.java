package com.returna.oraclepossim.model.restriction;

import com.returna.oraclepossim.model.decision.RefundDecision;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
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
import jakarta.persistence.UniqueConstraint;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;

/**
 * The current restriction for one scope. One row per scope, so two restrictions cannot disagree.
 * The first cycle's evidence columns are not rewritten. Later cycles and grants are appended as
 * {@link RestrictionEvent} rows, and only the operational columns on this row change.
 * The row is not removed when the score falls or the exposure window ends.
 */
@Entity
@Table(
        name = "operational_restrictions",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_operational_restriction_scope",
                columnNames = {"scope_type", "subject_id"})
)
public class OperationalRestriction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "scope_type", nullable = false, updatable = false, length = 16)
    private RestrictionScope scopeType;

    @Column(name = "subject_id", nullable = false, updatable = false)
    private long subjectId;

    @Enumerated(EnumType.STRING)
    @Column(name = "restriction_state", nullable = false, length = 32)
    private RestrictionState state;

    /** Identifies one activation. Authorization and exhaustion stay on this number until reactivation. */
    @Column(nullable = false)
    private int cycle;

    /** Reason for the current cycle. The original {@link #reason} column is the first cycle. */
    @Column(name = "current_reason", length = 64)
    private String currentReason;

    @Column(name = "action_sequence", nullable = false)
    private int actionSequence;

    @Column(nullable = false, updatable = false, length = 64)
    private String reason;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "return_transaction_id", nullable = false, updatable = false)
    private RetailTransaction returnTransaction;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "refund_decision_id", updatable = false)
    private RefundDecision decision;

    @Column(name = "behaviour_score", updatable = false)
    private Integer behaviourScore;

    @Column(name = "behaviour_band", updatable = false, length = 40)
    private String behaviourBand;

    @Column(name = "exposure_amount", updatable = false, precision = 19, scale = 2)
    private BigDecimal exposureAmount;

    @Column(name = "exposure_limit", updatable = false, precision = 19, scale = 2)
    private BigDecimal exposureLimit;

    @Column(name = "exposure_exceeded", nullable = false, updatable = false)
    private boolean exposureExceeded;

    @Column(updatable = false, length = 8)
    private String currency;

    @Column(name = "behaviour_policy_version", updatable = false, length = 128)
    private String behaviourPolicyVersion;

    @Column(name = "exposure_policy_version", updatable = false, length = 128)
    private String exposurePolicyVersion;

    @Column(name = "restriction_policy_version", nullable = false, updatable = false, length = 128)
    private String restrictionPolicyVersion;

    @Column(name = "manager_at", nullable = false, updatable = false)
    private int managerAt;

    @Column(name = "high_priority_at", nullable = false, updatable = false)
    private int highPriorityAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "authorized_amount", precision = 19, scale = 2)
    private BigDecimal authorizedAmount;

    @Column(name = "remaining_amount", precision = 19, scale = 2)
    private BigDecimal remainingAmount;

    @Column(name = "authorized_at")
    private Instant authorizedAt;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "authorization_decision", length = 16)
    private String authorizationDecision;

    @Column(length = 1000)
    private String justification;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "authorized_by_employee_id")
    private Employee authorizedBy;

    protected OperationalRestriction() {
    }

    public OperationalRestriction(RestrictionScope scopeType, long subjectId, String reason,
                                  RetailTransaction returnTransaction, RefundDecision decision,
                                  Integer behaviourScore, String behaviourBand,
                                  BigDecimal exposureAmount, BigDecimal exposureLimit, boolean exposureExceeded,
                                  String currency, String behaviourPolicyVersion, String exposurePolicyVersion,
                                  String restrictionPolicyVersion, int managerAt, int highPriorityAt,
                                  Instant createdAt) {
        this.scopeType = scopeType;
        this.subjectId = subjectId;
        this.state = RestrictionState.ACTIVE;
        this.cycle = 1;
        this.currentReason = reason;
        this.actionSequence = 0;
        this.reason = reason;
        this.returnTransaction = returnTransaction;
        this.decision = decision;
        this.behaviourScore = behaviourScore;
        this.behaviourBand = behaviourBand;
        this.exposureAmount = exposureAmount;
        this.exposureLimit = exposureLimit;
        this.exposureExceeded = exposureExceeded;
        this.currency = currency;
        this.behaviourPolicyVersion = behaviourPolicyVersion;
        this.exposurePolicyVersion = exposurePolicyVersion;
        this.restrictionPolicyVersion = restrictionPolicyVersion;
        this.managerAt = managerAt;
        this.highPriorityAt = highPriorityAt;
        this.createdAt = createdAt;
    }

    public Long getId() {
        return id;
    }

    public RestrictionScope getScopeType() {
        return scopeType;
    }

    public long getSubjectId() {
        return subjectId;
    }

    public RestrictionState getState() {
        return state;
    }

    public String getReason() {
        return reason;
    }

    public RetailTransaction getReturnTransaction() {
        return returnTransaction;
    }

    public RefundDecision getDecision() {
        return decision;
    }

    public Integer getBehaviourScore() {
        return behaviourScore;
    }

    public String getBehaviourBand() {
        return behaviourBand;
    }

    public BigDecimal getExposureAmount() {
        return exposureAmount;
    }

    public BigDecimal getExposureLimit() {
        return exposureLimit;
    }

    public boolean isExposureExceeded() {
        return exposureExceeded;
    }

    public String getCurrency() {
        return currency;
    }

    public String getBehaviourPolicyVersion() {
        return behaviourPolicyVersion;
    }

    public String getExposurePolicyVersion() {
        return exposurePolicyVersion;
    }

    public String getRestrictionPolicyVersion() {
        return restrictionPolicyVersion;
    }

    public int getManagerAt() {
        return managerAt;
    }

    public int getHighPriorityAt() {
        return highPriorityAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public int getCycle() {
        return cycle;
    }

    /** Reason that governs this cycle. The first cycle's stored reason is left in place. */
    public String currentReason() {
        return currentReason == null ? reason : currentReason;
    }

    public int getActionSequence() {
        return actionSequence;
    }

    public BigDecimal getAuthorizedAmount() {
        return authorizedAmount;
    }

    public BigDecimal getRemainingAmount() {
        return remainingAmount;
    }

    public Instant getAuthorizedAt() {
        return authorizedAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public String getAuthorizationDecision() {
        return authorizationDecision;
    }

    public String getJustification() {
        return justification;
    }

    public Employee getAuthorizedBy() {
        return authorizedBy;
    }

    /**
     * A grant can be used only while it is authorized, unexpired, and still has remaining amount.
     * A null amount asks whether any further operation is still inside the grant.
     */
    public boolean usable(Instant now, BigDecimal amount) {
        if (state != RestrictionState.AUTHORIZED || expiresAt == null || remainingAmount == null || now == null) {
            return false;
        }
        if (!now.isBefore(expiresAt)) {
            return false;
        }
        if (remainingAmount.signum() <= 0) {
            return false;
        }
        return amount == null || remainingAmount.compareTo(money(amount)) >= 0;
    }

    /** Active restrictions block. A grant blocks once it is expired or too small for the amount. */
    public boolean blocks(Instant now, BigDecimal amount) {
        if (state == RestrictionState.AUTHORIZED) {
            return !usable(now, amount);
        }
        return true;
    }

    public void grant(BigDecimal amount, Instant authorizedAt, Instant expiresAt, Employee manager, String justification) {
        this.state = RestrictionState.AUTHORIZED;
        this.authorizedAmount = amount;
        this.remainingAmount = amount;
        this.authorizedAt = authorizedAt;
        this.expiresAt = expiresAt;
        this.authorizationDecision = "AUTHORIZE";
        this.justification = justification;
        this.authorizedBy = manager;
        this.actionSequence = this.actionSequence + 1;
    }

    /** Ends a grant, or records that an active restriction stays active. History is not deleted. */
    public void maintain(String justification) {
        this.state = RestrictionState.ACTIVE;
        this.authorizedAmount = null;
        this.remainingAmount = null;
        this.authorizedAt = null;
        this.expiresAt = null;
        this.authorizationDecision = "MAINTAIN";
        this.justification = justification;
        this.authorizedBy = null;
        this.actionSequence = this.actionSequence + 1;
    }

    /**
     * Opens the next cycle on this same row. The first-cycle evidence columns stay as they were.
     */
    public void reactivate(String reason) {
        this.cycle = this.cycle + 1;
        this.state = RestrictionState.ACTIVE;
        this.currentReason = reason;
        this.authorizedAmount = null;
        this.remainingAmount = null;
        this.authorizedAt = null;
        this.expiresAt = null;
        this.authorizationDecision = null;
        this.justification = null;
        this.authorizedBy = null;
    }

    public BigDecimal consume(BigDecimal amount) {
        this.remainingAmount = money(this.remainingAmount.subtract(amount));
        this.actionSequence = this.actionSequence + 1;
        return this.remainingAmount;
    }

    private static BigDecimal money(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_UP);
    }
}
