package com.returna.oraclepossim.model.transaction;

import com.returna.oraclepossim.model.identity.Customer;
import com.returna.oraclepossim.model.identity.Employee;
import jakarta.persistence.CascadeType;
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
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(
        name = "retail_transactions",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_receipt_store_register_date",
                columnNames = {"receipt_number", "store_id", "register_id", "business_date"}
        )
)
public class RetailTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Version
    private Long version;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private TransactionType type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private TransactionStatus status;

    @Column(length = 64)
    private String receiptNumber;

    @Column(nullable = false, length = 32)
    private String storeId;

    @Column(nullable = false, length = 32)
    private String registerId;

    @Column(nullable = false)
    private LocalDate businessDate;

    @Column(nullable = false)
    private Instant occurredAt;

    /** Set when the refund settles. Null on historical completions; exposure does not invent one. */
    private Instant settledAt;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    /**
     * On a receipt return, the purchaser copied from the sale. On a blind return, the identified
     * customer. Exposure, behaviour, and history use this association. It is not a synthetic sale.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id")
    private Customer customer;

    /**
     * Cashier-identified returning customer. On a receipt return this is not the exposure subject.
     * On a blind return it is the same customer as {@code customer}.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "returning_customer_id")
    private Customer returningCustomer;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "original_transaction_id")
    private RetailTransaction originalTransaction;

    /** Null on a row written before this column existed. That row is a receipt return. */
    @Enumerated(EnumType.STRING)
    @Column(name = "return_basis", length = 16)
    private ReturnBasis returnBasis;

    /** Null on an older row. A receipt return is verified. A blind return is unavailable. */
    @Enumerated(EnumType.STRING)
    @Column(name = "purchase_verification", length = 16)
    private PurchaseVerification purchaseVerification;

    @OneToMany(mappedBy = "transaction", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<RetailTransactionLine> lines = new ArrayList<>();

    @OneToMany(mappedBy = "transaction", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<TenderLine> tenderLines = new ArrayList<>();

    protected RetailTransaction() {
    }

    public RetailTransaction(TransactionType type, TransactionStatus status, String storeId, String registerId,
                             LocalDate businessDate, Employee employee) {
        this.type = type;
        this.status = status;
        this.storeId = storeId;
        this.registerId = registerId;
        this.businessDate = businessDate;
        this.occurredAt = Instant.now();
        this.employee = employee;
    }

    public void addLine(RetailTransactionLine line) {
        getLines().add(line);
        line.setTransaction(this);
    }

    public void addTenderLine(TenderLine tenderLine) {
        getTenderLines().add(tenderLine);
        tenderLine.setTransaction(this);
    }

    public Long getId() {
        return id;
    }

    public Long getVersion() {
        return version;
    }

    public TransactionType getType() {
        return type;
    }

    public void setType(TransactionType type) {
        this.type = type;
    }

    public TransactionStatus getStatus() {
        return status;
    }

    public void setStatus(TransactionStatus status) {
        this.status = status;
    }

    public String getReceiptNumber() {
        return receiptNumber;
    }

    public void setReceiptNumber(String receiptNumber) {
        this.receiptNumber = receiptNumber;
    }

    public String getStoreId() {
        return storeId;
    }

    public void setStoreId(String storeId) {
        this.storeId = storeId;
    }

    public String getRegisterId() {
        return registerId;
    }

    public void setRegisterId(String registerId) {
        this.registerId = registerId;
    }

    public LocalDate getBusinessDate() {
        return businessDate;
    }

    public void setBusinessDate(LocalDate businessDate) {
        this.businessDate = businessDate;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public void setOccurredAt(Instant occurredAt) {
        this.occurredAt = occurredAt;
    }

    public Instant getSettledAt() {
        return settledAt;
    }

    public void setSettledAt(Instant settledAt) {
        this.settledAt = settledAt;
    }

    public Employee getEmployee() {
        return employee;
    }

    public void setEmployee(Employee employee) {
        this.employee = employee;
    }

    public Customer getCustomer() {
        return customer;
    }

    public void setCustomer(Customer customer) {
        this.customer = customer;
    }

    public Customer getReturningCustomer() {
        return returningCustomer;
    }

    public void setReturningCustomer(Customer returningCustomer) {
        this.returningCustomer = returningCustomer;
    }

    public RetailTransaction getOriginalTransaction() {
        return originalTransaction;
    }

    public void setOriginalTransaction(RetailTransaction originalTransaction) {
        this.originalTransaction = originalTransaction;
    }

    public ReturnBasis getReturnBasis() {
        return returnBasis == null ? ReturnBasis.RECEIPT : returnBasis;
    }

    public void setReturnBasis(ReturnBasis returnBasis) {
        this.returnBasis = returnBasis;
    }

    public PurchaseVerification getPurchaseVerification() {
        if (purchaseVerification != null) {
            return purchaseVerification;
        }
        return getReturnBasis() == ReturnBasis.BLIND
                ? PurchaseVerification.UNAVAILABLE
                : PurchaseVerification.VERIFIED;
    }

    public void setPurchaseVerification(PurchaseVerification purchaseVerification) {
        this.purchaseVerification = purchaseVerification;
    }

    public boolean isBlind() {
        return getReturnBasis() == ReturnBasis.BLIND;
    }

    public List<RetailTransactionLine> getLines() {
        return lines;
    }

    public List<TenderLine> getTenderLines() {
        return tenderLines;
    }
}
