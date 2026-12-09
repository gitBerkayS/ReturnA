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
        name = "pos_event_named_field",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_pos_named_field",
                columnNames = {"pos_event_id", "list_name", "position"}
        )
)
public class PosEventNamedField {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "pos_event_id", nullable = false, updatable = false)
    private PosEvent event;

    @Column(name = "list_name", nullable = false, updatable = false, length = 32)
    private String listName;

    @Column(nullable = false, updatable = false)
    private int position;

    @Column(name = "field_name", nullable = false, updatable = false, length = 64)
    private String fieldName;

    protected PosEventNamedField() {
    }

    public PosEventNamedField(String listName, int position, String fieldName) {
        this.listName = listName;
        this.position = position;
        this.fieldName = fieldName;
    }

    void setEvent(PosEvent event) {
        this.event = event;
    }

    public String getListName() {
        return listName;
    }

    public int getPosition() {
        return position;
    }

    public String getFieldName() {
        return fieldName;
    }
}
