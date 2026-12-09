package com.returna.oraclepossim.model.review;

import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "manager_reviews")
public class ManagerReview {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "return_transaction_id", nullable = false, unique = true)
    private RetailTransaction returnTransaction;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "manager_id", nullable = false)
    private Employee manager;

    @Column(nullable = false, length = 16)
    private String decision;

    @Column(length = 1000)
    private String note;

    @Column(nullable = false)
    private Instant decidedAt;

    protected ManagerReview() {
    }

    public ManagerReview(RetailTransaction returnTransaction, Employee manager, String decision, String note,
                         Instant decidedAt) {
        this.returnTransaction = returnTransaction;
        this.manager = manager;
        this.decision = decision;
        this.note = note;
        this.decidedAt = decidedAt;
    }

    public RetailTransaction getReturnTransaction() {
        return returnTransaction;
    }

    public Employee getManager() {
        return manager;
    }

    public String getDecision() {
        return decision;
    }

    public String getNote() {
        return note;
    }

    public Instant getDecidedAt() {
        return decidedAt;
    }
}
