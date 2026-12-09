package com.returna.oraclepossim.model.risk;

import com.returna.oraclepossim.authorization.AssessmentPayload;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "risk_assessments")
public class RiskAssessment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "return_transaction_id", nullable = false, unique = true)
    private RetailTransaction returnTransaction;

    @Column(nullable = false, length = 64)
    private String policyVersion;

    @Column(nullable = false)
    private int score;

    @Column(nullable = false, length = 16)
    private String level;

    @Column(nullable = false, length = 32)
    private String decision;

    @Column(nullable = false)
    private Instant evaluatedAt;

    @OneToMany(mappedBy = "assessment", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<RiskReason> reasons = new ArrayList<>();

    protected RiskAssessment() {
    }

    public RiskAssessment(RetailTransaction returnTransaction) {
        this.returnTransaction = returnTransaction;
    }

    public void replaceReasons(List<AssessmentPayload.Reason> incoming) {
        reasons.clear();
        if (incoming == null) {
            return;
        }
        for (AssessmentPayload.Reason reason : incoming) {
            if (reason == null || reason.code() == null || reason.code().isBlank()) {
                continue;
            }
            String detail = reason.detail() == null ? "" : reason.detail();
            if (detail.length() > 512) {
                detail = detail.substring(0, 512);
            }
            reasons.add(new RiskReason(this, reason.code(), reason.points(), detail));
        }
    }

    public Long getId() {
        return id;
    }

    public RetailTransaction getReturnTransaction() {
        return returnTransaction;
    }

    public String getPolicyVersion() {
        return policyVersion;
    }

    public void setPolicyVersion(String policyVersion) {
        this.policyVersion = policyVersion;
    }

    public int getScore() {
        return score;
    }

    public void setScore(int score) {
        this.score = score;
    }

    public String getLevel() {
        return level;
    }

    public void setLevel(String level) {
        this.level = level;
    }

    public String getDecision() {
        return decision;
    }

    public void setDecision(String decision) {
        this.decision = decision;
    }

    public Instant getEvaluatedAt() {
        return evaluatedAt;
    }

    public void setEvaluatedAt(Instant evaluatedAt) {
        this.evaluatedAt = evaluatedAt;
    }

    public List<RiskReason> getReasons() {
        return reasons;
    }
}
