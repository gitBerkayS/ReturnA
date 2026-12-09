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
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;

/** Append-only record of a restriction change. Rows are not updated. */
@Entity
@Table(
        name = "restriction_events",
        indexes = @Index(name = "idx_restriction_event_restriction", columnList = "restriction_id")
)
public class RestrictionEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "restriction_id", nullable = false, updatable = false)
    private OperationalRestriction restriction;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, updatable = false, length = 32)
    private RestrictionEventType eventType;

    @Column(nullable = false, updatable = false, length = 64)
    private String reason;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "return_transaction_id", nullable = false, updatable = false)
    private RetailTransaction returnTransaction;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "refund_decision_id", updatable = false)
    private RefundDecision decision;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "actor_employee_id", nullable = false, updatable = false)
    private Employee actor;

    @Column(updatable = false, length = 4000)
    private String evidence;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected RestrictionEvent() {
    }

    public RestrictionEvent(OperationalRestriction restriction, RestrictionEventType eventType, String reason,
                            RetailTransaction returnTransaction, RefundDecision decision, Employee actor,
                            String evidence, Instant createdAt) {
        this.restriction = restriction;
        this.eventType = eventType;
        this.reason = reason;
        this.returnTransaction = returnTransaction;
        this.decision = decision;
        this.actor = actor;
        this.evidence = evidence;
        this.createdAt = createdAt;
    }

    public Long getId() {
        return id;
    }

    public OperationalRestriction getRestriction() {
        return restriction;
    }

    public RestrictionEventType getEventType() {
        return eventType;
    }

    public String getReason() {
        return reason;
    }

    public String getEvidence() {
        return evidence;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
