package com.returna.oraclepossim.model.behaviour;

import com.returna.oraclepossim.service.behaviour.BehaviourContributionView;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.Instant;

@Entity
@Table(name = "behavioural_contributions")
public class BehaviourContribution {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "evaluation_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private BehaviourEvaluation evaluation;

    @Column(nullable = false, length = 16)
    private String scope;

    @Column(name = "anomaly_id", nullable = false, length = 64)
    private String anomalyId;

    @Column(nullable = false, length = 32)
    private String family;

    @Column(name = "source_return_id")
    private Long sourceReturnId;

    @Column(name = "activity_event_ids", nullable = false, length = 1000)
    private String activityEventIds;

    @Column(name = "occurrence_index", nullable = false)
    private int occurrenceIndex;

    @Column(name = "base_points", nullable = false)
    private int basePoints;

    @Column(name = "repetition_points", nullable = false)
    private int repetitionPoints;

    @Column(name = "intervention_points", nullable = false)
    private int interventionPoints;

    @Column(name = "awarded_points", nullable = false)
    private int awardedPoints;

    @Column(name = "included_points", nullable = false)
    private int includedPoints;

    @Column(name = "occurrence_cap", nullable = false)
    private int occurrenceCap;

    @Column(name = "family_cap", nullable = false)
    private int familyCap;

    @Column(name = "window_start")
    private Instant windowStart;

    @Column(name = "window_end")
    private Instant windowEnd;

    @Column(name = "window_end_inclusive", nullable = false)
    private boolean windowEndInclusive;

    @Column(nullable = false, length = 512)
    private String detail;

    protected BehaviourContribution() {
    }

    public BehaviourContribution(BehaviourEvaluation evaluation, BehaviourContributionView view) {
        this.evaluation = evaluation;
        this.scope = view.scope();
        this.anomalyId = view.anomalyId();
        this.family = view.family();
        this.sourceReturnId = view.sourceReturnId();
        this.activityEventIds = view.activityEventIds() == null ? "" : view.activityEventIds();
        this.occurrenceIndex = view.occurrenceIndex();
        this.basePoints = view.basePoints();
        this.repetitionPoints = view.repetitionPoints();
        this.interventionPoints = view.interventionPoints();
        this.awardedPoints = view.awardedPoints();
        this.includedPoints = view.includedPoints();
        this.occurrenceCap = view.occurrenceCap();
        this.familyCap = view.familyCap();
        this.windowStart = view.windowStart();
        this.windowEnd = view.windowEnd();
        this.windowEndInclusive = view.windowEndInclusive();
        this.detail = view.detail() == null ? "" : view.detail();
    }

    public String getScope() {
        return scope;
    }

    public String getAnomalyId() {
        return anomalyId;
    }

    public String getFamily() {
        return family;
    }

    public Long getSourceReturnId() {
        return sourceReturnId;
    }

    public String getActivityEventIds() {
        return activityEventIds;
    }

    public int getOccurrenceIndex() {
        return occurrenceIndex;
    }

    public int getBasePoints() {
        return basePoints;
    }

    public int getRepetitionPoints() {
        return repetitionPoints;
    }

    public int getInterventionPoints() {
        return interventionPoints;
    }

    public int getAwardedPoints() {
        return awardedPoints;
    }

    public int getIncludedPoints() {
        return includedPoints;
    }

    public int getOccurrenceCap() {
        return occurrenceCap;
    }

    public int getFamilyCap() {
        return familyCap;
    }

    public Instant getWindowStart() {
        return windowStart;
    }

    public Instant getWindowEnd() {
        return windowEnd;
    }

    public boolean isWindowEndInclusive() {
        return windowEndInclusive;
    }

    public String getDetail() {
        return detail;
    }
}
