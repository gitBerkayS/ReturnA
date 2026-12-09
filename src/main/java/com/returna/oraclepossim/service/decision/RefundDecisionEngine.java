package com.returna.oraclepossim.service.decision;

import com.returna.oraclepossim.authorization.AuthorizationDecision;

import java.util.ArrayList;
import java.util.List;

import static com.returna.oraclepossim.service.behaviour.BehaviourIds.ELEVATED;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.HIGH_PRIORITY_REVIEW;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.MANAGER_APPROVAL_RECOMMENDED;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.NORMAL;

/**
 * Combines the authorization route, the exposure ceiling, and the behavioural recommendation.
 * The route's {@code DENY} stays a denial. A behavioural score never denies by itself.
 * An approval does not clear a stop-loss or a manager-level behavioural recommendation.
 */
public final class RefundDecisionEngine {

    private RefundDecisionEngine() {
    }

    public static Verdict decide(Facts facts) {
        return decide(facts, false);
    }

    /**
     * {@code blindReturn} forces manager review unless the route denies the refund.
     * Receipt returns pass false and keep the previous precedence.
     */
    public static Verdict decide(Facts facts, boolean blindReturn) {
        if (facts == null || facts.route() == null || facts.mode() == null) {
            throw new IllegalArgumentException("route decision and behaviour mode are required");
        }
        List<String> reasons = new ArrayList<>(4);
        reasons.add(routeReason(facts.route()));
        reasons.add(facts.exposureExceeded() ? DecisionReasons.STOP_LOSS : DecisionReasons.EXPOSURE_WITHIN_LIMIT);
        reasons.add(behaviourReason(facts));
        if (blindReturn) {
            reasons.add(DecisionReasons.BLIND_RETURN_REVIEW);
        }

        if (facts.route() == AuthorizationDecision.DENY) {
            return new Verdict(AuthorizationDecision.DENY, DecisionReasons.ROUTE_DENY, reasons, false, null);
        }
        boolean highPriority = facts.mode() == BehaviourEnforcementMode.ENFORCE
                && HIGH_PRIORITY_REVIEW.equals(facts.behaviourRecommendation());
        boolean behaviourHold = facts.mode() == BehaviourEnforcementMode.ENFORCE
                && (highPriority || MANAGER_APPROVAL_RECOMMENDED.equals(facts.behaviourRecommendation()));
        boolean routeHold = facts.route() == AuthorizationDecision.MANAGER_REVIEW;
        if (routeHold || facts.exposureExceeded() || behaviourHold || blindReturn) {
            String governing = routeHold
                    ? DecisionReasons.ROUTE_MANAGER_REVIEW
                    : facts.exposureExceeded()
                    ? DecisionReasons.STOP_LOSS
                    : behaviourHold
                    ? highPriority
                    ? DecisionReasons.BEHAVIOUR_HIGH_PRIORITY_REVIEW
                    : DecisionReasons.BEHAVIOUR_MANAGER_APPROVAL_RECOMMENDED
                    : DecisionReasons.BLIND_RETURN_REVIEW;
            String priority = highPriority ? DecisionReasons.PRIORITY_HIGH : DecisionReasons.PRIORITY_STANDARD;
            return new Verdict(AuthorizationDecision.MANAGER_REVIEW, governing, reasons, true, priority);
        }
        return new Verdict(AuthorizationDecision.APPROVE, DecisionReasons.ROUTE_APPROVE, reasons, false, null);
    }

    private static String routeReason(AuthorizationDecision route) {
        return switch (route) {
            case APPROVE -> DecisionReasons.ROUTE_APPROVE;
            case MANAGER_REVIEW -> DecisionReasons.ROUTE_MANAGER_REVIEW;
            case DENY -> DecisionReasons.ROUTE_DENY;
        };
    }

    private static String behaviourReason(Facts facts) {
        if (facts.mode() == BehaviourEnforcementMode.SHADOW) {
            return DecisionReasons.BEHAVIOUR_SHADOW;
        }
        if (facts.behaviourRecommendation() == null) {
            throw new IllegalArgumentException("An enforced decision requires a behavioural recommendation");
        }
        return switch (facts.behaviourRecommendation()) {
            case NORMAL -> DecisionReasons.BEHAVIOUR_NORMAL;
            case ELEVATED -> DecisionReasons.BEHAVIOUR_ELEVATED;
            case MANAGER_APPROVAL_RECOMMENDED -> DecisionReasons.BEHAVIOUR_MANAGER_APPROVAL_RECOMMENDED;
            case HIGH_PRIORITY_REVIEW -> DecisionReasons.BEHAVIOUR_HIGH_PRIORITY_REVIEW;
            default -> throw new IllegalArgumentException(
                    "Unknown behavioural recommendation: " + facts.behaviourRecommendation());
        };
    }

    public record Facts(
            AuthorizationDecision route,
            boolean exposureExceeded,
            BehaviourEnforcementMode mode,
            String behaviourRecommendation
    ) {
    }

    public record Verdict(
            AuthorizationDecision outcome,
            String governingReason,
            List<String> reasonCodes,
            boolean managerReviewRequired,
            String reviewPriority
    ) {
        public Verdict {
            reasonCodes = reasonCodes == null ? List.of() : List.copyOf(reasonCodes);
        }
    }
}
