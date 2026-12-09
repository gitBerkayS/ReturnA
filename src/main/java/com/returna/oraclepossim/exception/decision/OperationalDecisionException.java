package com.returna.oraclepossim.exception.decision;

import com.returna.oraclepossim.service.decision.DecisionReasons;

/**
 * The settlement transaction could not finish a required check. The refund is left uncommitted
 * so a later {@code complete} can retry it. The reason is operational. It is not a behaviour point.
 */
public class OperationalDecisionException extends RuntimeException {

    private final String reason;

    public OperationalDecisionException(String reason, RuntimeException cause) {
        super(message(reason), cause);
        this.reason = reason;
    }

    public String reason() {
        return reason;
    }

    private static String message(String reason) {
        if (DecisionReasons.BEHAVIOUR_EVALUATION_FAILED.equals(reason)) {
            return "Behavioural evaluation is unavailable";
        }
        if (DecisionReasons.FINANCIAL_EVALUATION_FAILED.equals(reason)) {
            return "Financial evaluation is unavailable";
        }
        if (DecisionReasons.DECISION_PERSISTENCE_FAILED.equals(reason)) {
            return "The refund decision could not be stored";
        }
        if (DecisionReasons.RESTRICTION_PERSISTENCE_FAILED.equals(reason)) {
            return "The operational restriction could not be stored";
        }
        return "The refund decision could not be completed";
    }
}
