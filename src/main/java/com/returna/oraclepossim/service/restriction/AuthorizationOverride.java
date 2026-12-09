package com.returna.oraclepossim.service.restriction;

import com.returna.oraclepossim.authorization.AuthorizationDecision;
import com.returna.oraclepossim.service.decision.DecisionReasons;
import com.returna.oraclepossim.service.decision.RefundDecisionEngine.Verdict;

import java.util.ArrayList;
import java.util.List;

/**
 * A live grant may settle a route approval that the engine would hold for a condition the grant
 * already covers. It does not turn a route denial, a route manager review, or a blind-return
 * review into an approval, and it does not remove the original reason codes.
 */
public final class AuthorizationOverride {

    private AuthorizationOverride() {
    }

    public static Verdict apply(AuthorizationDecision route, Verdict verdict,
                                boolean stopLossWaived, boolean behaviourWaived) {
        if (route != AuthorizationDecision.APPROVE || verdict == null
                || verdict.outcome() != AuthorizationDecision.MANAGER_REVIEW) {
            return verdict;
        }
        if (DecisionReasons.ROUTE_MANAGER_REVIEW.equals(verdict.governingReason())) {
            return verdict;
        }
        if (verdict.reasonCodes().contains(DecisionReasons.BLIND_RETURN_REVIEW)) {
            return verdict;
        }
        boolean exposureHold = verdict.reasonCodes().contains(DecisionReasons.STOP_LOSS);
        boolean behaviourHold = verdict.reasonCodes().contains(DecisionReasons.BEHAVIOUR_MANAGER_APPROVAL_RECOMMENDED)
                || verdict.reasonCodes().contains(DecisionReasons.BEHAVIOUR_HIGH_PRIORITY_REVIEW);
        if (exposureHold && !stopLossWaived) {
            return verdict;
        }
        if (behaviourHold && !behaviourWaived) {
            return verdict;
        }
        if (!exposureHold && !behaviourHold) {
            return verdict;
        }
        List<String> reasons = new ArrayList<>(verdict.reasonCodes());
        if (!reasons.contains(DecisionReasons.AUTHORIZATION_WITHIN_GRANT)) {
            reasons.add(DecisionReasons.AUTHORIZATION_WITHIN_GRANT);
        }
        return new Verdict(
                AuthorizationDecision.APPROVE,
                DecisionReasons.AUTHORIZATION_WITHIN_GRANT,
                reasons,
                false,
                null);
    }
}
