package com.returna.oraclepossim.service.restriction;

import com.returna.oraclepossim.service.restriction.RestrictionPolicyEngine.Trigger;

import java.util.List;

/**
 * What one refund decision will do to the scopes it touches. {@code blocksSettlement} means
 * the refund must not settle. The waiver flags are true only when a live grant already covers
 * that kind of hold, so a step-up that restricted nobody is not waived.
 */
public record RestrictionPlan(
        boolean blocksSettlement,
        boolean existingBlock,
        boolean stopLossCovered,
        boolean behaviouralTriggersCovered,
        boolean hasBehaviouralTrigger,
        List<Trigger> creates,
        List<Trigger> reactivations
) {
    public RestrictionPlan {
        creates = creates == null ? List.of() : List.copyOf(creates);
        reactivations = reactivations == null ? List.of() : List.copyOf(reactivations);
    }
}
