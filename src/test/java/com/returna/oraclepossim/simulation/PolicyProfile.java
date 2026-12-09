package com.returna.oraclepossim.simulation;

import com.returna.oraclepossim.service.decision.BehaviourEnforcementMode;

/**
 * Comparisons the study can execute.
 *
 * <p>Production has no switch that turns exposure off. {@link #LEGACY_TRANSACTION} and
 * {@link #CUMULATIVE_BEHAVIOUR} pass {@code exposureExceeded=false} into {@code RefundDecisionEngine}.
 * That is a baseline evaluation. It does not remove the ceiling from the application.
 * Legacy profiles call {@code ReturnaPolicy} and then the same engine with behaviour in shadow,
 * so a v1 deny stays a deny and a v1 approval can still be tightened by exposure when that
 * baseline includes it.
 *
 * <p>{@link #CURRENT_SHADOW} matches the application defaults: the local route approves, behaviour
 * is recorded and does not hold, both ceilings are enforced, and restrictions are off.
 */
public enum PolicyProfile {
    CURRENT_SHADOW(false, true, BehaviourEnforcementMode.SHADOW, false),
    LEGACY_TRANSACTION(true, false, BehaviourEnforcementMode.SHADOW, false),
    LEGACY_WITH_EXPOSURE(true, true, BehaviourEnforcementMode.SHADOW, false),
    CUMULATIVE_BEHAVIOUR(false, false, BehaviourEnforcementMode.ENFORCE, false),
    BEHAVIOUR_AND_EXPOSURE(false, true, BehaviourEnforcementMode.ENFORCE, false),
    RESTRICTIONS(false, true, BehaviourEnforcementMode.ENFORCE, true);

    private final boolean legacyRoute;
    private final boolean exposure;
    private final BehaviourEnforcementMode behaviour;
    private final boolean restrictions;

    PolicyProfile(boolean legacyRoute, boolean exposure, BehaviourEnforcementMode behaviour, boolean restrictions) {
        this.legacyRoute = legacyRoute;
        this.exposure = exposure;
        this.behaviour = behaviour;
        this.restrictions = restrictions;
    }

    public boolean legacyRoute() {
        return legacyRoute;
    }

    public boolean exposure() {
        return exposure;
    }

    public BehaviourEnforcementMode behaviour() {
        return behaviour;
    }

    public boolean restrictions() {
        return restrictions;
    }
}
