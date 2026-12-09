package com.returna.oraclepossim.service.restriction;

import com.returna.oraclepossim.authorization.AuthorizationDecision;
import com.returna.oraclepossim.service.decision.DecisionReasons;
import com.returna.oraclepossim.service.decision.RefundDecisionEngine.Verdict;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuthorizationOverrideTest {

    @Test
    void aCoveredStopLossMaySettleAndKeepsTheOriginalReason() {
        Verdict held = new Verdict(
                AuthorizationDecision.MANAGER_REVIEW,
                DecisionReasons.STOP_LOSS,
                List.of(DecisionReasons.ROUTE_APPROVE, DecisionReasons.STOP_LOSS, DecisionReasons.BEHAVIOUR_SHADOW),
                true,
                DecisionReasons.PRIORITY_STANDARD);

        Verdict settled = AuthorizationOverride.apply(AuthorizationDecision.APPROVE, held, true, true);

        assertEquals(AuthorizationDecision.APPROVE, settled.outcome());
        assertEquals(DecisionReasons.AUTHORIZATION_WITHIN_GRANT, settled.governingReason());
        assertTrue(settled.reasonCodes().contains(DecisionReasons.STOP_LOSS));
        assertTrue(settled.reasonCodes().contains(DecisionReasons.AUTHORIZATION_WITHIN_GRANT));
    }

    @Test
    void aRouteDenialAndARouteReviewAreNotOverridden() {
        Verdict denied = new Verdict(
                AuthorizationDecision.DENY,
                DecisionReasons.ROUTE_DENY,
                List.of(DecisionReasons.ROUTE_DENY),
                false,
                null);
        assertEquals(AuthorizationDecision.DENY,
                AuthorizationOverride.apply(AuthorizationDecision.DENY, denied, true, true).outcome());

        Verdict review = new Verdict(
                AuthorizationDecision.MANAGER_REVIEW,
                DecisionReasons.ROUTE_MANAGER_REVIEW,
                List.of(DecisionReasons.ROUTE_MANAGER_REVIEW, DecisionReasons.STOP_LOSS),
                true,
                DecisionReasons.PRIORITY_STANDARD);
        assertEquals(DecisionReasons.ROUTE_MANAGER_REVIEW,
                AuthorizationOverride.apply(AuthorizationDecision.APPROVE, review, true, true).governingReason());
    }

    @Test
    void aBlindReturnReviewIsNotWaivedByAGrant() {
        Verdict held = new Verdict(
                AuthorizationDecision.MANAGER_REVIEW,
                DecisionReasons.STOP_LOSS,
                List.of(DecisionReasons.ROUTE_APPROVE, DecisionReasons.STOP_LOSS,
                        DecisionReasons.BEHAVIOUR_SHADOW, DecisionReasons.BLIND_RETURN_REVIEW),
                true,
                DecisionReasons.PRIORITY_STANDARD);

        Verdict unchanged = AuthorizationOverride.apply(AuthorizationDecision.APPROVE, held, true, true);

        assertEquals(AuthorizationDecision.MANAGER_REVIEW, unchanged.outcome());
        assertEquals(DecisionReasons.STOP_LOSS, unchanged.governingReason());
        assertTrue(unchanged.reasonCodes().contains(DecisionReasons.BLIND_RETURN_REVIEW));
    }

    @Test
    void anUncoveredBehaviourHoldStaysAHold() {
        Verdict held = new Verdict(
                AuthorizationDecision.MANAGER_REVIEW,
                DecisionReasons.BEHAVIOUR_MANAGER_APPROVAL_RECOMMENDED,
                List.of(DecisionReasons.ROUTE_APPROVE, DecisionReasons.EXPOSURE_WITHIN_LIMIT,
                        DecisionReasons.BEHAVIOUR_MANAGER_APPROVAL_RECOMMENDED),
                true,
                DecisionReasons.PRIORITY_STANDARD);

        Verdict unchanged = AuthorizationOverride.apply(AuthorizationDecision.APPROVE, held, true, false);

        assertEquals(AuthorizationDecision.MANAGER_REVIEW, unchanged.outcome());
        assertEquals(DecisionReasons.BEHAVIOUR_MANAGER_APPROVAL_RECOMMENDED, unchanged.governingReason());
    }
}
