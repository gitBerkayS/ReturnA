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

import java.math.BigDecimal;

@Entity
@Table(
        name = "pos_event_confirmed_item",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_pos_confirmed_item",
                columnNames = {"pos_event_id", "position"}
        )
)
public class PosEventConfirmedItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "pos_event_id", nullable = false, updatable = false)
    private PosEvent event;

    @Column(nullable = false, updatable = false)
    private int position;

    @Column(name = "item_id", nullable = false, updatable = false, length = 64)
    private String itemId;

    @Column(nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal quantity;

    protected PosEventConfirmedItem() {
    }

    public PosEventConfirmedItem(int position, String itemId, BigDecimal quantity) {
        this.position = position;
        this.itemId = itemId;
        this.quantity = quantity;
    }

    void setEvent(PosEvent event) {
        this.event = event;
    }

    public int getPosition() {
        return position;
    }

    public String getItemId() {
        return itemId;
    }

    public BigDecimal getQuantity() {
        return quantity;
    }
}
