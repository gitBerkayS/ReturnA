package com.returna.oraclepossim.service.decision;

import com.returna.oraclepossim.authorization.AuthorizationDecision;
import com.returna.oraclepossim.service.behaviour.BehaviourPolicy;
import com.returna.oraclepossim.service.decision.RefundDecisionEngine.Facts;
import com.returna.oraclepossim.service.decision.RefundDecisionEngine.Verdict;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static com.returna.oraclepossim.service.behaviour.BehaviourIds.ELEVATED;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.HIGH_PRIORITY_REVIEW;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.MANAGER_APPROVAL_RECOMMENDED;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.NORMAL;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RefundDecisionEngineTest {

    @ParameterizedTest(name = "{0} stopLoss={1} {2} behaviour={3}")
    @MethodSource("combinations")
    void precedence(AuthorizationDecision route, boolean stopLoss, BehaviourEnforcementMode mode, String behaviour,
                    AuthorizationDecision outcome, String governing, String priority) {
        Verdict verdict = RefundDecisionEngine.decide(new Facts(route, stopLoss, mode, behaviour));

        assertEquals(outcome, verdict.outcome());
        assertEquals(governing, verdict.governingReason());
        assertEquals(priority, verdict.reviewPriority());
        assertEquals(outcome == AuthorizationDecision.MANAGER_REVIEW, verdict.managerReviewRequired());
        assertTrue(verdict.reasonCodes().contains(routeCode(route)));
        assertTrue(verdict.reasonCodes().contains(stopLoss
                ? DecisionReasons.STOP_LOSS
                : DecisionReasons.EXPOSURE_WITHIN_LIMIT));
        assertTrue(verdict.reasonCodes().contains(mode == BehaviourEnforcementMode.SHADOW
                ? DecisionReasons.BEHAVIOUR_SHADOW
                : behaviourCode(behaviour)));
        assertEquals(3, verdict.reasonCodes().size());
        if (behaviour != null && (HIGH_PRIORITY_REVIEW.equals(behaviour) || MANAGER_APPROVAL_RECOMMENDED.equals(behaviour))) {
            assertFalse(verdict.outcome() == AuthorizationDecision.DENY && route != AuthorizationDecision.DENY);
        }
    }

    @Test
    void shadowModeIgnoresAHighBehaviouralRecommendation() {
        Verdict verdict = RefundDecisionEngine.decide(new Facts(
                AuthorizationDecision.APPROVE, false, BehaviourEnforcementMode.SHADOW, HIGH_PRIORITY_REVIEW));
        assertEquals(AuthorizationDecision.APPROVE, verdict.outcome());
        assertTrue(verdict.reasonCodes().contains(DecisionReasons.BEHAVIOUR_SHADOW));
        assertFalse(verdict.reasonCodes().contains(DecisionReasons.BEHAVIOUR_HIGH_PRIORITY_REVIEW));
    }

    @Test
    void aBlindReturnIsHeldWithoutChangingAReceiptApproval() {
        Verdict held = RefundDecisionEngine.decide(new Facts(
                AuthorizationDecision.APPROVE, false, BehaviourEnforcementMode.SHADOW, null), true);
        assertEquals(AuthorizationDecision.MANAGER_REVIEW, held.outcome());
        assertEquals(DecisionReasons.BLIND_RETURN_REVIEW, held.governingReason());
        assertEquals(DecisionReasons.PRIORITY_STANDARD, held.reviewPriority());
        assertTrue(held.reasonCodes().contains(DecisionReasons.ROUTE_APPROVE));
        assertTrue(held.reasonCodes().contains(DecisionReasons.EXPOSURE_WITHIN_LIMIT));
        assertTrue(held.reasonCodes().contains(DecisionReasons.BEHAVIOUR_SHADOW));
        assertEquals(4, held.reasonCodes().size());

        Verdict denied = RefundDecisionEngine.decide(new Facts(
                AuthorizationDecision.DENY, false, BehaviourEnforcementMode.SHADOW, null), true);
        assertEquals(AuthorizationDecision.DENY, denied.outcome());
        assertEquals(DecisionReasons.ROUTE_DENY, denied.governingReason());
        assertTrue(denied.reasonCodes().contains(DecisionReasons.BLIND_RETURN_REVIEW));

        Verdict stopLoss = RefundDecisionEngine.decide(new Facts(
                AuthorizationDecision.APPROVE, true, BehaviourEnforcementMode.SHADOW, null), true);
        assertEquals(DecisionReasons.STOP_LOSS, stopLoss.governingReason());
        assertTrue(stopLoss.reasonCodes().contains(DecisionReasons.BLIND_RETURN_REVIEW));
    }

    @Test
    void enforcedBehaviourRequiresARecommendation() {
        assertThrows(IllegalArgumentException.class, () -> RefundDecisionEngine.decide(new Facts(
                AuthorizationDecision.APPROVE, false, BehaviourEnforcementMode.ENFORCE, null)));
    }

    @Test
    void unknownEnforcementModeIsRejected() {
        BehaviourPolicy policy = new BehaviourPolicy();
        assertEquals(BehaviourEnforcementMode.SHADOW, policy.enforcementMode());
        policy.setEnforcement("ENFORCE");
        assertEquals(BehaviourEnforcementMode.ENFORCE, policy.enforcementMode());
        policy.setEnforcement("beta");
        assertThrows(IllegalStateException.class, policy::enforcementMode);
    }

    private static Stream<Arguments> combinations() {
        return Stream.of(
                row(AuthorizationDecision.APPROVE, false, BehaviourEnforcementMode.SHADOW, null,
                        AuthorizationDecision.APPROVE, DecisionReasons.ROUTE_APPROVE, null),
                row(AuthorizationDecision.APPROVE, true, BehaviourEnforcementMode.SHADOW, null,
                        AuthorizationDecision.MANAGER_REVIEW, DecisionReasons.STOP_LOSS, DecisionReasons.PRIORITY_STANDARD),
                row(AuthorizationDecision.MANAGER_REVIEW, false, BehaviourEnforcementMode.SHADOW, null,
                        AuthorizationDecision.MANAGER_REVIEW, DecisionReasons.ROUTE_MANAGER_REVIEW, DecisionReasons.PRIORITY_STANDARD),
                row(AuthorizationDecision.MANAGER_REVIEW, true, BehaviourEnforcementMode.SHADOW, null,
                        AuthorizationDecision.MANAGER_REVIEW, DecisionReasons.ROUTE_MANAGER_REVIEW, DecisionReasons.PRIORITY_STANDARD),
                row(AuthorizationDecision.DENY, false, BehaviourEnforcementMode.SHADOW, null,
                        AuthorizationDecision.DENY, DecisionReasons.ROUTE_DENY, null),
                row(AuthorizationDecision.DENY, true, BehaviourEnforcementMode.SHADOW, null,
                        AuthorizationDecision.DENY, DecisionReasons.ROUTE_DENY, null),

                row(AuthorizationDecision.APPROVE, false, BehaviourEnforcementMode.ENFORCE, NORMAL,
                        AuthorizationDecision.APPROVE, DecisionReasons.ROUTE_APPROVE, null),
                row(AuthorizationDecision.APPROVE, true, BehaviourEnforcementMode.ENFORCE, NORMAL,
                        AuthorizationDecision.MANAGER_REVIEW, DecisionReasons.STOP_LOSS, DecisionReasons.PRIORITY_STANDARD),
                row(AuthorizationDecision.MANAGER_REVIEW, false, BehaviourEnforcementMode.ENFORCE, NORMAL,
                        AuthorizationDecision.MANAGER_REVIEW, DecisionReasons.ROUTE_MANAGER_REVIEW, DecisionReasons.PRIORITY_STANDARD),
                row(AuthorizationDecision.MANAGER_REVIEW, true, BehaviourEnforcementMode.ENFORCE, NORMAL,
                        AuthorizationDecision.MANAGER_REVIEW, DecisionReasons.ROUTE_MANAGER_REVIEW, DecisionReasons.PRIORITY_STANDARD),
                row(AuthorizationDecision.DENY, false, BehaviourEnforcementMode.ENFORCE, NORMAL,
                        AuthorizationDecision.DENY, DecisionReasons.ROUTE_DENY, null),
                row(AuthorizationDecision.DENY, true, BehaviourEnforcementMode.ENFORCE, NORMAL,
                        AuthorizationDecision.DENY, DecisionReasons.ROUTE_DENY, null),

                row(AuthorizationDecision.APPROVE, false, BehaviourEnforcementMode.ENFORCE, ELEVATED,
                        AuthorizationDecision.APPROVE, DecisionReasons.ROUTE_APPROVE, null),
                row(AuthorizationDecision.APPROVE, true, BehaviourEnforcementMode.ENFORCE, ELEVATED,
                        AuthorizationDecision.MANAGER_REVIEW, DecisionReasons.STOP_LOSS, DecisionReasons.PRIORITY_STANDARD),
                row(AuthorizationDecision.MANAGER_REVIEW, false, BehaviourEnforcementMode.ENFORCE, ELEVATED,
                        AuthorizationDecision.MANAGER_REVIEW, DecisionReasons.ROUTE_MANAGER_REVIEW, DecisionReasons.PRIORITY_STANDARD),
                row(AuthorizationDecision.MANAGER_REVIEW, true, BehaviourEnforcementMode.ENFORCE, ELEVATED,
                        AuthorizationDecision.MANAGER_REVIEW, DecisionReasons.ROUTE_MANAGER_REVIEW, DecisionReasons.PRIORITY_STANDARD),
                row(AuthorizationDecision.DENY, false, BehaviourEnforcementMode.ENFORCE, ELEVATED,
                        AuthorizationDecision.DENY, DecisionReasons.ROUTE_DENY, null),
                row(AuthorizationDecision.DENY, true, BehaviourEnforcementMode.ENFORCE, ELEVATED,
                        AuthorizationDecision.DENY, DecisionReasons.ROUTE_DENY, null),

                row(AuthorizationDecision.APPROVE, false, BehaviourEnforcementMode.ENFORCE, MANAGER_APPROVAL_RECOMMENDED,
                        AuthorizationDecision.MANAGER_REVIEW, DecisionReasons.BEHAVIOUR_MANAGER_APPROVAL_RECOMMENDED, DecisionReasons.PRIORITY_STANDARD),
                row(AuthorizationDecision.APPROVE, true, BehaviourEnforcementMode.ENFORCE, MANAGER_APPROVAL_RECOMMENDED,
                        AuthorizationDecision.MANAGER_REVIEW, DecisionReasons.STOP_LOSS, DecisionReasons.PRIORITY_STANDARD),
                row(AuthorizationDecision.MANAGER_REVIEW, false, BehaviourEnforcementMode.ENFORCE, MANAGER_APPROVAL_RECOMMENDED,
                        AuthorizationDecision.MANAGER_REVIEW, DecisionReasons.ROUTE_MANAGER_REVIEW, DecisionReasons.PRIORITY_STANDARD),
                row(AuthorizationDecision.MANAGER_REVIEW, true, BehaviourEnforcementMode.ENFORCE, MANAGER_APPROVAL_RECOMMENDED,
                        AuthorizationDecision.MANAGER_REVIEW, DecisionReasons.ROUTE_MANAGER_REVIEW, DecisionReasons.PRIORITY_STANDARD),
                row(AuthorizationDecision.DENY, false, BehaviourEnforcementMode.ENFORCE, MANAGER_APPROVAL_RECOMMENDED,
                        AuthorizationDecision.DENY, DecisionReasons.ROUTE_DENY, null),
                row(AuthorizationDecision.DENY, true, BehaviourEnforcementMode.ENFORCE, MANAGER_APPROVAL_RECOMMENDED,
                        AuthorizationDecision.DENY, DecisionReasons.ROUTE_DENY, null),

                row(AuthorizationDecision.APPROVE, false, BehaviourEnforcementMode.ENFORCE, HIGH_PRIORITY_REVIEW,
                        AuthorizationDecision.MANAGER_REVIEW, DecisionReasons.BEHAVIOUR_HIGH_PRIORITY_REVIEW, DecisionReasons.PRIORITY_HIGH),
                row(AuthorizationDecision.APPROVE, true, BehaviourEnforcementMode.ENFORCE, HIGH_PRIORITY_REVIEW,
                        AuthorizationDecision.MANAGER_REVIEW, DecisionReasons.STOP_LOSS, DecisionReasons.PRIORITY_HIGH),
                row(AuthorizationDecision.MANAGER_REVIEW, false, BehaviourEnforcementMode.ENFORCE, HIGH_PRIORITY_REVIEW,
                        AuthorizationDecision.MANAGER_REVIEW, DecisionReasons.ROUTE_MANAGER_REVIEW, DecisionReasons.PRIORITY_HIGH),
                row(AuthorizationDecision.MANAGER_REVIEW, true, BehaviourEnforcementMode.ENFORCE, HIGH_PRIORITY_REVIEW,
                        AuthorizationDecision.MANAGER_REVIEW, DecisionReasons.ROUTE_MANAGER_REVIEW, DecisionReasons.PRIORITY_HIGH),
                row(AuthorizationDecision.DENY, false, BehaviourEnforcementMode.ENFORCE, HIGH_PRIORITY_REVIEW,
                        AuthorizationDecision.DENY, DecisionReasons.ROUTE_DENY, null),
                row(AuthorizationDecision.DENY, true, BehaviourEnforcementMode.ENFORCE, HIGH_PRIORITY_REVIEW,
                        AuthorizationDecision.DENY, DecisionReasons.ROUTE_DENY, null));
    }

    private static Arguments row(AuthorizationDecision route, boolean stopLoss, BehaviourEnforcementMode mode,
                                 String behaviour, AuthorizationDecision outcome, String governing, String priority) {
        return Arguments.of(route, stopLoss, mode, behaviour, outcome, governing, priority);
    }

    private static String routeCode(AuthorizationDecision route) {
        return switch (route) {
            case APPROVE -> DecisionReasons.ROUTE_APPROVE;
            case MANAGER_REVIEW -> DecisionReasons.ROUTE_MANAGER_REVIEW;
            case DENY -> DecisionReasons.ROUTE_DENY;
        };
    }

    private static String behaviourCode(String behaviour) {
        return switch (behaviour) {
            case NORMAL -> DecisionReasons.BEHAVIOUR_NORMAL;
            case ELEVATED -> DecisionReasons.BEHAVIOUR_ELEVATED;
            case MANAGER_APPROVAL_RECOMMENDED -> DecisionReasons.BEHAVIOUR_MANAGER_APPROVAL_RECOMMENDED;
            case HIGH_PRIORITY_REVIEW -> DecisionReasons.BEHAVIOUR_HIGH_PRIORITY_REVIEW;
            default -> throw new IllegalArgumentException(behaviour);
        };
    }
}
