package com.returna.oraclepossim.model.transaction;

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

import java.math.BigDecimal;

@Entity
@Table(name = "tender_lines")
public class TenderLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "transaction_id", nullable = false)
    private RetailTransaction transaction;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private TenderType type;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    protected TenderLine() {
    }

    public TenderLine(TenderType type, BigDecimal amount) {
        this.type = type;
        this.amount = amount;
    }

    public Long getId() {
        return id;
    }

    public RetailTransaction getTransaction() {
        return transaction;
    }

    public void setTransaction(RetailTransaction transaction) {
        this.transaction = transaction;
    }

    public TenderType getType() {
        return type;
    }

    public void setType(TenderType type) {
        this.type = type;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }
}
