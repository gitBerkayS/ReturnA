package com.returna.oraclepossim.service.decision;

/**
 * Stable codes stored on a refund decision. A code that did not govern the outcome is still stored.
 * Operational failure codes are activity evidence. They are not behavioural points and they are not
 * written onto a decision row, because that row is rolled back with the settlement.
 */
public final class DecisionReasons {

    public static final String ROUTE_APPROVE = "ROUTE_APPROVE";
    public static final String ROUTE_MANAGER_REVIEW = "ROUTE_MANAGER_REVIEW";
    public static final String ROUTE_DENY = "ROUTE_DENY";
    public static final String STOP_LOSS = "STOP_LOSS";
    public static final String EXPOSURE_WITHIN_LIMIT = "EXPOSURE_WITHIN_LIMIT";
    public static final String BEHAVIOUR_NORMAL = "BEHAVIOUR_NORMAL";
    public static final String BEHAVIOUR_ELEVATED = "BEHAVIOUR_ELEVATED";
    public static final String BEHAVIOUR_MANAGER_APPROVAL_RECOMMENDED = "BEHAVIOUR_MANAGER_APPROVAL_RECOMMENDED";
    public static final String BEHAVIOUR_HIGH_PRIORITY_REVIEW = "BEHAVIOUR_HIGH_PRIORITY_REVIEW";
    public static final String BEHAVIOUR_SHADOW = "BEHAVIOUR_SHADOW";

    public static final String SCOPE_RESTRICTED = "SCOPE_RESTRICTED";

    /**
     * Settlement was allowed inside a live scope grant. The ceiling and the score are unchanged.
     * The original hold codes stay on the decision beside this one.
     */
    public static final String AUTHORIZATION_WITHIN_GRANT = "AUTHORIZATION_WITHIN_GRANT";

    public static final String BEHAVIOUR_EVALUATION_FAILED = "BEHAVIOUR_EVALUATION_FAILED";
    public static final String FINANCIAL_EVALUATION_FAILED = "FINANCIAL_EVALUATION_FAILED";
    public static final String DECISION_PERSISTENCE_FAILED = "DECISION_PERSISTENCE_FAILED";
    public static final String RESTRICTION_PERSISTENCE_FAILED = "RESTRICTION_PERSISTENCE_FAILED";

    /**
     * A blind return must be reviewed before it settles. This is a business rule.
     * It is not a behavioural point and a scope grant does not waive it.
     */
    public static final String BLIND_RETURN_REVIEW = "BLIND_RETURN_REVIEW";

    public static final String PRIORITY_STANDARD = "STANDARD";
    public static final String PRIORITY_HIGH = "HIGH";

    private DecisionReasons() {
    }
}
