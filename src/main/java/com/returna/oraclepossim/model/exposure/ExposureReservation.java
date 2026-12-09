package com.returna.oraclepossim.model.exposure;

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
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * One financial claim for one return. Settled and reserved exposure are this row changing state,
 * so a completed refund is not added on top of the reservation that authorized it.
 */
@Entity
@Table(
        name = "exposure_reservations",
        uniqueConstraints = @UniqueConstraint(name = "uk_exposure_reservation_return", columnNames = "return_transaction_id")
)
public class ExposureReservation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "return_transaction_id", nullable = false, unique = true)
    private RetailTransaction returnTransaction;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, length = 8)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ReservationState state;

    @Column(nullable = false)
    private Instant reservedAt;

    private Instant settledAt;

    private Instant releasedAt;

    @Column(nullable = false, length = 64)
    private String policyVersion;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal customerLimit;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal employeeLimit;

    @Version
    private Long version;

    protected ExposureReservation() {
    }

    public ExposureReservation(RetailTransaction returnTransaction, BigDecimal amount, String currency,
                               Instant reservedAt, String policyVersion, BigDecimal customerLimit,
                               BigDecimal employeeLimit) {
        this.returnTransaction = returnTransaction;
        this.amount = amount;
        this.currency = currency;
        this.state = ReservationState.RESERVED;
        this.reservedAt = reservedAt;
        this.policyVersion = policyVersion;
        this.customerLimit = customerLimit;
        this.employeeLimit = employeeLimit;
    }

    public void reclaim(BigDecimal amount, Instant reservedAt, String policyVersion,
                        BigDecimal customerLimit, BigDecimal employeeLimit) {
        this.amount = amount;
        this.state = ReservationState.RESERVED;
        this.reservedAt = reservedAt;
        this.settledAt = null;
        this.releasedAt = null;
        this.policyVersion = policyVersion;
        this.customerLimit = customerLimit;
        this.employeeLimit = employeeLimit;
    }

    public void release(Instant releasedAt) {
        this.state = ReservationState.RELEASED;
        this.releasedAt = releasedAt;
    }

    public void settle(BigDecimal amount, Instant settledAt) {
        this.amount = amount;
        this.state = ReservationState.SETTLED;
        this.settledAt = settledAt;
        this.releasedAt = null;
    }

    public Long getId() {
        return id;
    }

    public RetailTransaction getReturnTransaction() {
        return returnTransaction;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }

    public String getCurrency() {
        return currency;
    }

    public ReservationState getState() {
        return state;
    }

    public Instant getReservedAt() {
        return reservedAt;
    }

    public Instant getSettledAt() {
        return settledAt;
    }

    public Instant getReleasedAt() {
        return releasedAt;
    }

    public String getPolicyVersion() {
        return policyVersion;
    }

    public BigDecimal getCustomerLimit() {
        return customerLimit;
    }

    public BigDecimal getEmployeeLimit() {
        return employeeLimit;
    }

    public Long getVersion() {
        return version;
    }
}
