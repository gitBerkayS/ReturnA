package com.returna.oraclepossim.service.restriction;

/**
 * Why a scope was restricted. These are not behavioural point codes and they do not change
 * the scoring weights. A combined step-up that holds one return is not one of these reasons.
 */
public final class RestrictionReasons {

    /** The subject's own score reached {@code managerAt} and not {@code highPriorityAt}. */
    public static final String BEHAVIOUR_MANAGER_THRESHOLD = "BEHAVIOUR_MANAGER_THRESHOLD";

    /** The subject's own score reached {@code highPriorityAt}. */
    public static final String BEHAVIOUR_HIGH_PRIORITY = "BEHAVIOUR_HIGH_PRIORITY";

    /** That subject's exposure ceiling was exceeded and the reservation is being retained. */
    public static final String STOP_LOSS = "STOP_LOSS";

    /** The same subject independently met both the behavioural and the stop-loss rules. */
    public static final String BEHAVIOUR_AND_STOP_LOSS = "BEHAVIOUR_AND_STOP_LOSS";

    private RestrictionReasons() {
    }
}
