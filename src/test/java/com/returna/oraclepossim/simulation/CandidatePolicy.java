package com.returna.oraclepossim.simulation;

import com.returna.oraclepossim.service.behaviour.BehaviourPolicy;

/**
 * A reviewed candidate. It is not copied into application properties and it does not change
 * the policy objects used by the running service.
 */
public final class CandidatePolicy {

    private CandidatePolicy() {
    }

    public static Tuned recommended() {
        BehaviourPolicy policy = new BehaviourPolicy();
        policy.setTenderBase(20);
        return new Tuned(
                "tender-base-20",
                "Unapplied candidate from the calibration sweep. Phase 7.1 does not adopt it. "
                        + "Raising the tender base from 12 to 20 changes the second in-window divergence "
                        + "from an elevated employee score to a manager score, and it can also hold one divergence "
                        + "when another scope is already elevated. "
                        + "The same records describe a legitimate second cash or store-credit refund. "
                        + "The independent validation set does not separate those readings, so the candidate stays unapplied.",
                policy,
                Limits.defaults());
    }

    public record Tuned(String name, String rationale, BehaviourPolicy policy, Limits limits) {
    }
}
