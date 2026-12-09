package com.returna.oraclepossim.model.activity;

import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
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
import jakarta.persistence.UniqueConstraint;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(
        name = "activity_events",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_activity_event_id", columnNames = "event_id"),
                @UniqueConstraint(name = "uk_activity_dedup", columnNames = "dedup_key")
        },
        indexes = {
                @Index(name = "idx_activity_employee_time", columnList = "employee_id, occurred_at"),
                @Index(name = "idx_activity_return_employee_time", columnList = "return_employee_id, occurred_at"),
                @Index(name = "idx_activity_customer_time", columnList = "customer_id, occurred_at"),
                @Index(name = "idx_activity_return_time", columnList = "return_transaction_id, occurred_at"),
                @Index(name = "idx_activity_sale_time", columnList = "original_sale_id, occurred_at"),
                @Index(name = "idx_activity_type_time", columnList = "event_type, occurred_at"),
                @Index(name = "idx_activity_outcome_time", columnList = "outcome, occurred_at"),
                @Index(name = "idx_activity_return_type", columnList = "return_transaction_id, event_type")
        }
)
public class ActivityEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false, updatable = false, length = 36)
    private String eventId;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, updatable = false, length = 40)
    private ActivityEventType type;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id", nullable = false, updatable = false)
    private Employee employee;

    @Enumerated(EnumType.STRING)
    @Column(name = "employee_role", nullable = false, updatable = false, length = 32)
    private EmployeeRole employeeRole;

    @Column(name = "employee_username", nullable = false, updatable = false, length = 64)
    private String employeeUsername;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "return_employee_id", updatable = false)
    private Employee returnEmployee;

    @Enumerated(EnumType.STRING)
    @Column(name = "return_employee_role", updatable = false, length = 32)
    private EmployeeRole returnEmployeeRole;

    @Column(name = "return_employee_username", updatable = false, length = 64)
    private String returnEmployeeUsername;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id", updatable = false)
    private Customer customer;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "return_transaction_id", updatable = false)
    private RetailTransaction returnTransaction;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "original_sale_id", updatable = false)
    private RetailTransaction originalSale;

    @Column(updatable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(updatable = false, length = 8)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 32)
    private ActivityOutcome outcome;

    @Column(name = "correlation_id", updatable = false, length = 64)
    private String correlationId;

    @Column(name = "dedup_key", updatable = false, length = 160)
    private String dedupKey;

    @Column(updatable = false, length = 2000)
    private String evidence;

    protected ActivityEvent() {
    }

    public ActivityEvent(String eventId, ActivityEventType type, Instant occurredAt, Employee employee,
                         EmployeeRole employeeRole, String employeeUsername, Employee returnEmployee,
                         EmployeeRole returnEmployeeRole, String returnEmployeeUsername, Customer customer,
                         RetailTransaction returnTransaction, RetailTransaction originalSale, BigDecimal amount,
                         String currency, ActivityOutcome outcome, String correlationId, String dedupKey,
                         String evidence) {
        this.eventId = eventId;
        this.type = type;
        this.occurredAt = occurredAt;
        this.employee = employee;
        this.employeeRole = employeeRole;
        this.employeeUsername = employeeUsername;
        this.returnEmployee = returnEmployee;
        this.returnEmployeeRole = returnEmployeeRole;
        this.returnEmployeeUsername = returnEmployeeUsername;
        this.customer = customer;
        this.returnTransaction = returnTransaction;
        this.originalSale = originalSale;
        this.amount = amount;
        this.currency = currency;
        this.outcome = outcome;
        this.correlationId = correlationId;
        this.dedupKey = dedupKey;
        this.evidence = evidence;
    }

    public Long getId() {
        return id;
    }

    public String getEventId() {
        return eventId;
    }

    public ActivityEventType getType() {
        return type;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public Employee getEmployee() {
        return employee;
    }

    public EmployeeRole getEmployeeRole() {
        return employeeRole;
    }

    public String getEmployeeUsername() {
        return employeeUsername;
    }

    public Employee getReturnEmployee() {
        return returnEmployee;
    }

    public EmployeeRole getReturnEmployeeRole() {
        return returnEmployeeRole;
    }

    public String getReturnEmployeeUsername() {
        return returnEmployeeUsername;
    }

    public Customer getCustomer() {
        return customer;
    }

    public RetailTransaction getReturnTransaction() {
        return returnTransaction;
    }

    public RetailTransaction getOriginalSale() {
        return originalSale;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public ActivityOutcome getOutcome() {
        return outcome;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public String getDedupKey() {
        return dedupKey;
    }

    public String getEvidence() {
        return evidence;
    }
}
