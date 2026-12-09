package com.returna.oraclepossim.model.risk;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "risk_reasons")
public class RiskReason {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "assessment_id", nullable = false)
    private RiskAssessment assessment;

    @Column(nullable = false, length = 64)
    private String code;

    @Column(nullable = false)
    private int points;

    @Column(nullable = false, length = 512)
    private String detail;

    protected RiskReason() {
    }

    public RiskReason(RiskAssessment assessment, String code, int points, String detail) {
        this.assessment = assessment;
        this.code = code;
        this.points = points;
        this.detail = detail == null ? "" : detail;
    }

    public String getCode() {
        return code;
    }

    public int getPoints() {
        return points;
    }

    public String getDetail() {
        return detail;
    }
}
