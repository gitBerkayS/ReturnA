package com.returna.oraclepossim.model.posevent;

import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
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
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(
        name = "pos_event",
        uniqueConstraints = @UniqueConstraint(name = "uk_pos_event_id", columnNames = "event_id"),
        indexes = {
                @Index(name = "idx_pos_operator_time", columnList = "operator_id, occurred_at"),
                @Index(name = "idx_pos_approver_time", columnList = "approving_user_id, occurred_at"),
                @Index(name = "idx_pos_return_session", columnList = "return_session_id, return_sequence"),
                @Index(name = "idx_pos_client_tx_seq", columnList = "transaction_id, event_sequence"),
                @Index(name = "idx_pos_register", columnList = "register_organization_id, register_store_id, register_workstation_id, register_business_date, register_trans_seq"),
                @Index(name = "idx_pos_event_time", columnList = "event_name, occurred_at"),
                @Index(name = "idx_pos_actor_received", columnList = "actor_employee_id, received_at"),
                @Index(name = "idx_pos_return_tx", columnList = "return_transaction_id"),
                @Index(name = "idx_pos_sale_tx", columnList = "sale_transaction_id")
        }
)
public class PosEvent {

    public static final String CLIENT_REPORTED = "CLIENT";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_name", nullable = false, updatable = false, length = 64)
    private String eventName;

    @Column(name = "event_id", nullable = false, updatable = false, length = 128)
    private String eventId;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Column(name = "received_at", nullable = false, updatable = false)
    private Instant receivedAt;

    @Column(name = "event_sequence", nullable = false, updatable = false)
    private long eventSequence;

    @Column(name = "return_session_id", updatable = false, length = 64)
    private String returnSessionId;

    @Column(name = "return_sequence", updatable = false)
    private Integer returnSequence;

    @Column(name = "transaction_id", updatable = false, length = 64)
    private String transactionId;

    @Column(name = "operator_id", nullable = false, updatable = false, length = 64)
    private String operatorId;

    @Column(name = "approving_user_id", updatable = false, length = 64)
    private String approvingUserId;

    @Column(name = "actor_role", nullable = false, updatable = false, length = 16)
    private String reportedActorRole;

    @Column(name = "actor_identity_source", nullable = false, updatable = false, length = 64)
    private String reportedIdentitySource;

    @Column(name = "register_organization_id", nullable = false, updatable = false, length = 32)
    private String organizationId;

    @Column(name = "register_store_id", nullable = false, updatable = false, length = 32)
    private String storeId;

    @Column(name = "register_workstation_id", nullable = false, updatable = false, length = 32)
    private String workstationId;

    @Column(name = "register_business_date", nullable = false, updatable = false)
    private LocalDate businessDate;

    @Column(name = "register_till_id", nullable = false, updatable = false, length = 32)
    private String tillId;

    @Column(name = "register_trans_seq", updatable = false)
    private Integer transSeq;

    @Column(name = "intent_action", nullable = false, updatable = false, length = 64)
    private String intentAction;

    @Column(name = "intent_entry_method", nullable = false, updatable = false, length = 16)
    private String entryMethod;

    @Column(nullable = false, updatable = false, length = 64)
    private String screen;

    @Column(nullable = false, updatable = false, length = 16)
    private String source;

    @Column(nullable = false, updatable = false)
    private boolean persisted;

    @Column(name = "evidence_source", nullable = false, updatable = false, length = 16)
    private String evidenceSource;

    @Column(name = "payload_sha256", nullable = false, updatable = false, length = 64)
    private String payloadSha256;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "actor_employee_id", nullable = false, updatable = false)
    private Employee actorEmployee;

    @Column(name = "actor_username", nullable = false, updatable = false, length = 64)
    private String actorUsername;

    @Enumerated(EnumType.STRING)
    @Column(name = "actor_employee_role", nullable = false, updatable = false, length = 32)
    private EmployeeRole actorEmployeeRole;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "return_transaction_id", updatable = false)
    private RetailTransaction returnTransaction;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "sale_transaction_id", updatable = false)
    private RetailTransaction saleTransaction;

    @Embedded
    private PosEventDetail detail = new PosEventDetail();

    @OneToMany(mappedBy = "event", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("position")
    private List<PosEventNamedField> namedFields = new ArrayList<>();

    @OneToMany(mappedBy = "event", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("position")
    private List<PosEventConfirmedItem> confirmedItems = new ArrayList<>();

    @OneToMany(mappedBy = "event", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("position")
    private List<PosEventRelatedTransaction> relatedTransactions = new ArrayList<>();

    protected PosEvent() {
    }

    public PosEvent(String eventName, String eventId, Instant occurredAt, Instant receivedAt, long eventSequence,
                    String returnSessionId, Integer returnSequence, String transactionId, String operatorId,
                    String approvingUserId, String reportedActorRole, String reportedIdentitySource,
                    String organizationId, String storeId, String workstationId, LocalDate businessDate,
                    String tillId, Integer transSeq, String intentAction, String entryMethod, String screen,
                    String source, boolean clientPersisted, String payloadSha256, Employee actorEmployee,
                    RetailTransaction returnTransaction, RetailTransaction saleTransaction) {
        this.eventName = eventName;
        this.eventId = eventId;
        this.occurredAt = occurredAt;
        this.receivedAt = receivedAt;
        this.eventSequence = eventSequence;
        this.returnSessionId = returnSessionId;
        this.returnSequence = returnSequence;
        this.transactionId = transactionId;
        this.operatorId = operatorId;
        this.approvingUserId = approvingUserId;
        this.reportedActorRole = reportedActorRole;
        this.reportedIdentitySource = reportedIdentitySource;
        this.organizationId = organizationId;
        this.storeId = storeId;
        this.workstationId = workstationId;
        this.businessDate = businessDate;
        this.tillId = tillId;
        this.transSeq = transSeq;
        this.intentAction = intentAction;
        this.entryMethod = entryMethod;
        this.screen = screen;
        this.source = source;
        this.persisted = clientPersisted;
        this.evidenceSource = CLIENT_REPORTED;
        this.payloadSha256 = payloadSha256;
        this.actorEmployee = actorEmployee;
        this.actorUsername = actorEmployee.getUsername();
        this.actorEmployeeRole = actorEmployee.getRole();
        this.returnTransaction = returnTransaction;
        this.saleTransaction = saleTransaction;
    }

    public void addNamedField(PosEventNamedField field) {
        namedFields.add(field);
        field.setEvent(this);
    }

    public void addConfirmedItem(PosEventConfirmedItem item) {
        confirmedItems.add(item);
        item.setEvent(this);
    }

    public void addRelatedTransaction(PosEventRelatedTransaction related) {
        relatedTransactions.add(related);
        related.setEvent(this);
    }

    public Long getId() {
        return id;
    }

    public String getEventName() {
        return eventName;
    }

    public String getEventId() {
        return eventId;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public Instant getReceivedAt() {
        return receivedAt;
    }

    public long getEventSequence() {
        return eventSequence;
    }

    public String getReturnSessionId() {
        return returnSessionId;
    }

    public Integer getReturnSequence() {
        return returnSequence;
    }

    public String getTransactionId() {
        return transactionId;
    }

    public String getOperatorId() {
        return operatorId;
    }

    public String getApprovingUserId() {
        return approvingUserId;
    }

    public String getReportedActorRole() {
        return reportedActorRole;
    }

    public String getReportedIdentitySource() {
        return reportedIdentitySource;
    }

    public String getOrganizationId() {
        return organizationId;
    }

    public String getStoreId() {
        return storeId;
    }

    public String getWorkstationId() {
        return workstationId;
    }

    public LocalDate getBusinessDate() {
        return businessDate;
    }

    public String getTillId() {
        return tillId;
    }

    public Integer getTransSeq() {
        return transSeq;
    }

    public String getIntentAction() {
        return intentAction;
    }

    public String getEntryMethod() {
        return entryMethod;
    }

    public String getScreen() {
        return screen;
    }

    public String getSource() {
        return source;
    }

    public boolean isClientPersisted() {
        return persisted;
    }

    public String getEvidenceSource() {
        return evidenceSource;
    }

    public String getPayloadSha256() {
        return payloadSha256;
    }

    public Employee getActorEmployee() {
        return actorEmployee;
    }

    public String getActorUsername() {
        return actorUsername;
    }

    public EmployeeRole getActorEmployeeRole() {
        return actorEmployeeRole;
    }

    public RetailTransaction getReturnTransaction() {
        return returnTransaction;
    }

    public RetailTransaction getSaleTransaction() {
        return saleTransaction;
    }

    public PosEventDetail getDetail() {
        return detail;
    }

    public List<PosEventNamedField> getNamedFields() {
        return namedFields;
    }

    public List<PosEventConfirmedItem> getConfirmedItems() {
        return confirmedItems;
    }

    public List<PosEventRelatedTransaction> getRelatedTransactions() {
        return relatedTransactions;
    }
}
