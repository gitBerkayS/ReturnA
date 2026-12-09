package com.returna.oraclepossim.service.behaviour;

public enum BehaviourAttemptStatus {
    COMPLETED,
    PENDING_MANAGER,
    DENIED,
    /**
     * The return being decided, before the authorization outcome is stored.
     * It counts with held and completed attempts for cumulative signals, and it is not
     * a completed return, so cashier velocity does not depend on approval versus a hold.
     */
    CANDIDATE
}
