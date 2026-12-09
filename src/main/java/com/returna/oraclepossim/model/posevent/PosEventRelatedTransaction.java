package com.returna.oraclepossim.model.posevent;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

@Entity
@Table(
        name = "pos_event_related_transaction",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_pos_related_tx",
                columnNames = {"pos_event_id", "position"}
        )
)
public class PosEventRelatedTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "pos_event_id", nullable = false, updatable = false)
    private PosEvent event;

    @Column(nullable = false, updatable = false)
    private int position;

    @Column(name = "related_transaction_id", nullable = false, updatable = false, length = 64)
    private String relatedTransactionId;

    protected PosEventRelatedTransaction() {
    }

    public PosEventRelatedTransaction(int position, String relatedTransactionId) {
        this.position = position;
        this.relatedTransactionId = relatedTransactionId;
    }

    void setEvent(PosEvent event) {
        this.event = event;
    }

    public int getPosition() {
        return position;
    }

    public String getRelatedTransactionId() {
        return relatedTransactionId;
    }
}
