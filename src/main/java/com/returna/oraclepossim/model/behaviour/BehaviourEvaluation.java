package com.returna.oraclepossim.model.behaviour;

import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.service.behaviour.BehaviourContributionView;
import com.returna.oraclepossim.service.behaviour.BehaviourResult;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "behavioural_evaluations", indexes = {
        @Index(name = "idx_behaviour_return", columnList = "return_transaction_id"),
        @Index(name = "idx_behaviour_customer_time", columnList = "customer_id, evaluated_at"),
        @Index(name = "idx_behaviour_employee_time", columnList = "employee_id, evaluated_at")
})
public class BehaviourEvaluation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "return_transaction_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private RetailTransaction returnTransaction;

    @Column(name = "policy_version", nullable = false, length = 64)
    private String policyVersion;

    @Column(name = "evaluated_at", nullable = false)
    private Instant evaluatedAt;

    @Column(name = "zone_id", nullable = false, length = 64)
    private String zoneId;

    @Column(name = "customer_id")
    private Long customerId;

    @Column(name = "employee_id", nullable = false)
    private long employeeId;

    @Column(name = "transaction_score", nullable = false)
    private int transactionScore;

    @Column(name = "transaction_raw_score", nullable = false)
    private int transactionRawScore;

    @Column(name = "customer_score")
    private Integer customerScore;

    @Column(name = "customer_raw_score")
    private Integer customerRawScore;

    @Column(name = "employee_score", nullable = false)
    private int employeeScore;

    @Column(name = "employee_raw_score", nullable = false)
    private int employeeRawScore;

    @Column(nullable = false, length = 40)
    private String recommendation;

    @Column(name = "customer_recommendation", length = 40)
    private String customerRecommendation;

    @Column(name = "employee_recommendation", nullable = false, length = 40)
    private String employeeRecommendation;

    @Column(name = "elevated_at", nullable = false)
    private int elevatedAt;

    @Column(name = "manager_at", nullable = false)
    private int managerAt;

    @Column(name = "high_priority_at", nullable = false)
    private int highPriorityAt;

    @Column(name = "scope_cap", nullable = false)
    private int scopeCap;

    @Column(name = "transaction_cap", nullable = false)
    private int transactionCap;

    @OneToMany(mappedBy = "evaluation", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<BehaviourContribution> contributions = new ArrayList<>();

    protected BehaviourEvaluation() {
    }

    public BehaviourEvaluation(RetailTransaction returnTransaction, BehaviourResult result) {
        this.returnTransaction = returnTransaction;
        this.policyVersion = result.policyVersion();
        this.evaluatedAt = result.evaluatedAt();
        this.zoneId = result.zoneId();
        this.customerId = result.customerId();
        this.employeeId = result.employeeId();
        this.transactionScore = result.transactionScore();
        this.transactionRawScore = result.transactionRawScore();
        this.customerScore = result.customerScore();
        this.customerRawScore = result.customerRawScore();
        this.employeeScore = result.employeeScore();
        this.employeeRawScore = result.employeeRawScore();
        this.recommendation = result.recommendation();
        this.customerRecommendation = result.customerRecommendation();
        this.employeeRecommendation = result.employeeRecommendation();
        this.elevatedAt = result.elevatedAt();
        this.managerAt = result.managerAt();
        this.highPriorityAt = result.highPriorityAt();
        this.scopeCap = result.scopeCap();
        this.transactionCap = result.transactionCap();
        for (BehaviourContributionView view : result.contributions()) {
            contributions.add(new BehaviourContribution(this, view));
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

    public Instant getEvaluatedAt() {
        return evaluatedAt;
    }

    public String getZoneId() {
        return zoneId;
    }

    public Long getCustomerId() {
        return customerId;
    }

    public long getEmployeeId() {
        return employeeId;
    }

    public int getTransactionScore() {
        return transactionScore;
    }

    public int getTransactionRawScore() {
        return transactionRawScore;
    }

    public Integer getCustomerScore() {
        return customerScore;
    }

    public Integer getCustomerRawScore() {
        return customerRawScore;
    }

    public int getEmployeeScore() {
        return employeeScore;
    }

    public int getEmployeeRawScore() {
        return employeeRawScore;
    }

    public String getRecommendation() {
        return recommendation;
    }

    public String getCustomerRecommendation() {
        return customerRecommendation;
    }

    public String getEmployeeRecommendation() {
        return employeeRecommendation;
    }

    public int getElevatedAt() {
        return elevatedAt;
    }

    public int getManagerAt() {
        return managerAt;
    }

    public int getHighPriorityAt() {
        return highPriorityAt;
    }

    public int getScopeCap() {
        return scopeCap;
    }

    public int getTransactionCap() {
        return transactionCap;
    }

    public List<BehaviourContribution> getContributions() {
        return contributions;
    }
}
