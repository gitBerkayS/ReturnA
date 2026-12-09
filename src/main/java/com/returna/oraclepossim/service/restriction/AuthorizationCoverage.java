package com.returna.oraclepossim.service.restriction;

/**
 * Which later qualification a grant already accepted. A covered reason does not open another
 * cycle. A stricter or different reason is new risk and needs another manager decision.
 *
 * <p>A combined grant covers either part on its own, and a later evaluation that is still both.
 * High priority covers a later score that only reaches the manager line. Nothing else is implied:
 * stop-loss does not cover behaviour, and a manager-line grant does not cover high priority.
 */
public final class AuthorizationCoverage {

    private AuthorizationCoverage() {
    }

    public static boolean covers(String authorizedReason, String newReason) {
        if (authorizedReason == null || newReason == null) {
            return false;
        }
        if (authorizedReason.equals(newReason)) {
            return true;
        }
        if (RestrictionReasons.BEHAVIOUR_AND_STOP_LOSS.equals(authorizedReason)) {
            return RestrictionReasons.STOP_LOSS.equals(newReason)
                    || RestrictionReasons.BEHAVIOUR_MANAGER_THRESHOLD.equals(newReason)
                    || RestrictionReasons.BEHAVIOUR_HIGH_PRIORITY.equals(newReason);
        }
        return RestrictionReasons.BEHAVIOUR_HIGH_PRIORITY.equals(authorizedReason)
                && RestrictionReasons.BEHAVIOUR_MANAGER_THRESHOLD.equals(newReason);
    }

    public static boolean behavioural(String reason) {
        return RestrictionReasons.BEHAVIOUR_MANAGER_THRESHOLD.equals(reason)
                || RestrictionReasons.BEHAVIOUR_HIGH_PRIORITY.equals(reason)
                || RestrictionReasons.BEHAVIOUR_AND_STOP_LOSS.equals(reason);
    }
}
