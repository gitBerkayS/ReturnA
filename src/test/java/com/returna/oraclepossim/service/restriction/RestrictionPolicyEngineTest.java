package com.returna.oraclepossim.service.restriction;

import com.returna.oraclepossim.PosSimApplication;
import com.returna.oraclepossim.authorization.AuthorizationDecision;
import com.returna.oraclepossim.model.restriction.RestrictionScope;
import com.returna.oraclepossim.service.decision.BehaviourEnforcementMode;
import com.returna.oraclepossim.service.restriction.RestrictionPolicyEngine.Input;
import com.returna.oraclepossim.service.restriction.RestrictionPolicyEngine.Subject;
import com.returna.oraclepossim.service.restriction.RestrictionPolicyEngine.Trigger;
import org.junit.jupiter.api.Test;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;

import java.math.BigDecimal;
import java.util.List;

import static com.returna.oraclepossim.service.behaviour.BehaviourIds.ELEVATED;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.HIGH_PRIORITY_REVIEW;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.MANAGER_APPROVAL_RECOMMENDED;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.NORMAL;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RestrictionPolicyEngineTest {

    private static final int MANAGER = 40;
    private static final int HIGH = 70;

    @Test
    void scoreJustBelowTheManagerLineDoesNotRestrictThatSubject() {
        assertTrue(triggers(true, AuthorizationDecision.APPROVE, customer(1, 39, ELEVATED, false), employee(2, 19, NORMAL, false)).isEmpty());
    }

    @Test
    void scoreAtTheManagerLineRestrictsOnlyThatSubject() {
        List<Trigger> triggers = triggers(true, AuthorizationDecision.APPROVE,
                customer(1, MANAGER, MANAGER_APPROVAL_RECOMMENDED, false),
                employee(2, MANAGER - 1, ELEVATED, false));

        assertEquals(List.of(RestrictionScope.CUSTOMER), scopes(triggers));
        assertEquals(RestrictionReasons.BEHAVIOUR_MANAGER_THRESHOLD, triggers.get(0).reason());
        assertEquals(MANAGER, triggers.get(0).behaviourScore());
        assertEquals(MANAGER, triggers.get(0).managerAt());
        assertEquals(HIGH, triggers.get(0).highPriorityAt());
    }

    @Test
    void scoreAtTheHighPriorityLineUsesThatReason() {
        List<Trigger> triggers = triggers(true, AuthorizationDecision.APPROVE,
                customer(1, HIGH - 1, MANAGER_APPROVAL_RECOMMENDED, false),
                employee(2, HIGH, HIGH_PRIORITY_REVIEW, false));

        assertEquals(List.of(RestrictionScope.CUSTOMER, RestrictionScope.EMPLOYEE), scopes(triggers));
        assertEquals(RestrictionReasons.BEHAVIOUR_MANAGER_THRESHOLD, triggers.get(0).reason());
        assertEquals(RestrictionReasons.BEHAVIOUR_HIGH_PRIORITY, triggers.get(1).reason());
    }

    @Test
    void combinedStepUpDoesNotRestrictSubjectsBelowTheManagerLine() {
        List<Trigger> triggers = triggers(true, AuthorizationDecision.APPROVE,
                customer(1, 25, ELEVATED, false),
                employee(2, 25, ELEVATED, false));

        assertTrue(triggers.isEmpty());
    }

    @Test
    void eachSubjectAtTheManagerLineIsRestrictedOnItsOwnScore() {
        List<Trigger> triggers = triggers(true, AuthorizationDecision.APPROVE,
                customer(8, 40, MANAGER_APPROVAL_RECOMMENDED, false),
                employee(9, 70, HIGH_PRIORITY_REVIEW, false));

        assertEquals(40, triggers.get(0).behaviourScore());
        assertEquals(70, triggers.get(1).behaviourScore());
        assertEquals(RestrictionReasons.BEHAVIOUR_MANAGER_THRESHOLD, triggers.get(0).reason());
        assertEquals(RestrictionReasons.BEHAVIOUR_HIGH_PRIORITY, triggers.get(1).reason());
    }

    @Test
    void stopLossRestrictsOnlyTheSubjectThatExceededItsOwnCeiling() {
        List<Trigger> customerOnly = triggers(false, AuthorizationDecision.APPROVE,
                customer(1, null, null, true), employee(2, null, null, false));
        List<Trigger> employeeOnly = triggers(false, AuthorizationDecision.APPROVE,
                customer(1, null, null, false), employee(2, null, null, true));
        List<Trigger> both = triggers(false, AuthorizationDecision.MANAGER_REVIEW,
                customer(1, null, null, true), employee(2, null, null, true));

        assertEquals(List.of(RestrictionScope.CUSTOMER), scopes(customerOnly));
        assertEquals(RestrictionReasons.STOP_LOSS, customerOnly.get(0).reason());
        assertEquals(List.of(RestrictionScope.EMPLOYEE), scopes(employeeOnly));
        assertEquals(List.of(RestrictionScope.CUSTOMER, RestrictionScope.EMPLOYEE), scopes(both));
    }

    @Test
    void anEqualCeilingIsNotAStopLossRestriction() {
        assertTrue(triggers(false, AuthorizationDecision.APPROVE,
                customer(1, null, null, false), employee(2, null, null, false)).isEmpty());
    }

    @Test
    void aRouteHoldByItselfDoesNotRestrict() {
        assertTrue(triggers(true, AuthorizationDecision.MANAGER_REVIEW,
                customer(1, 20, ELEVATED, false), employee(2, 0, NORMAL, false)).isEmpty());
    }

    @Test
    void aDenialKeepsABehaviouralRestrictionAndDropsTheReleasedCeiling() {
        List<Trigger> triggers = triggers(true, AuthorizationDecision.DENY,
                customer(1, 80, HIGH_PRIORITY_REVIEW, true),
                employee(2, 10, NORMAL, true));

        assertEquals(List.of(RestrictionScope.CUSTOMER), scopes(triggers));
        assertEquals(RestrictionReasons.BEHAVIOUR_HIGH_PRIORITY, triggers.get(0).reason());
        assertTrue(triggers.get(0).exposureExceeded());
    }

    @Test
    void shadowModeDoesNotCreateABehaviouralRestriction() {
        List<Trigger> triggers = triggers(false, AuthorizationDecision.APPROVE,
                customer(1, 90, HIGH_PRIORITY_REVIEW, false),
                employee(2, 90, HIGH_PRIORITY_REVIEW, true));

        assertEquals(List.of(RestrictionScope.EMPLOYEE), scopes(triggers));
        assertEquals(RestrictionReasons.STOP_LOSS, triggers.get(0).reason());
        assertEquals(null, triggers.get(0).behaviourPolicyVersion());
    }

    @Test
    void enforcementOffCreatesNothing() {
        Input input = input(false, true, AuthorizationDecision.APPROVE,
                customer(1, 100, HIGH_PRIORITY_REVIEW, true),
                employee(2, 100, HIGH_PRIORITY_REVIEW, true));
        assertTrue(RestrictionPolicyEngine.triggers(input).isEmpty());
        assertTrue(RestrictionPolicyEngine.triggers(null).isEmpty());
    }

    @Test
    void aMissingCustomerDoesNotRestrictAnyoneForThatAbsence() {
        List<Trigger> triggers = triggers(true, AuthorizationDecision.APPROVE,
                null, employee(4, 10, NORMAL, false));
        assertTrue(triggers.isEmpty());
    }

    @Test
    void bothRulesOnOneSubjectAreRecordedTogether() {
        List<Trigger> triggers = triggers(true, AuthorizationDecision.APPROVE,
                customer(1, 70, HIGH_PRIORITY_REVIEW, true),
                employee(2, 0, NORMAL, false));

        assertEquals(1, triggers.size());
        assertEquals(RestrictionReasons.BEHAVIOUR_AND_STOP_LOSS, triggers.get(0).reason());
        assertEquals(70, triggers.get(0).behaviourScore());
        assertTrue(triggers.get(0).exposureExceeded());
    }

    @Test
    void aNullScoreDoesNotBehaveAsAManagerScore() {
        assertTrue(triggers(true, AuthorizationDecision.APPROVE,
                customer(1, null, MANAGER_APPROVAL_RECOMMENDED, false),
                employee(2, null, HIGH_PRIORITY_REVIEW, false)).isEmpty());
    }

    @Test
    void policyRejectsUnknownValuesAndKeepsShadowFromEnablingBehaviouralRestrictions() {
        RestrictionPolicy policy = new RestrictionPolicy();
        assertEquals(RestrictionEnforcement.OFF, policy.mode());
        assertFalse(policy.enabled());
        assertFalse(policy.behaviouralRestrictions(BehaviourEnforcementMode.ENFORCE));

        policy.setEnforcement("ENFORCE");
        assertEquals(RestrictionEnforcement.ENFORCE, policy.mode());
        assertTrue(policy.behaviouralRestrictions(BehaviourEnforcementMode.ENFORCE));
        assertFalse(policy.behaviouralRestrictions(BehaviourEnforcementMode.SHADOW));

        policy.setEnforcement("beta");
        assertThrows(IllegalStateException.class, policy::mode);
        policy.setEnforcement("enforce");
        policy.setPolicyVersion("  ");
        assertThrows(IllegalStateException.class, policy::validate);
    }

    @Test
    void unknownEnforcementPreventsStartup() {
        SpringApplication application = new SpringApplication(PosSimApplication.class);
        application.setRegisterShutdownHook(false);
        application.setBannerMode(Banner.Mode.OFF);
        Exception failure = assertThrows(Exception.class, () -> application.run(
                "--spring.profiles.active=test",
                "--server.port=0",
                "--spring.datasource.url=jdbc:h2:mem:restriction-bad;DB_CLOSE_DELAY=-1",
                "--possim.restriction.enforcement=beta"));
        assertTrue(cause(failure).contains("possim.restriction.enforcement must be off or enforce"), failure.toString());
    }

    private static List<Trigger> triggers(boolean behavioural, AuthorizationDecision route, Subject customer, Subject employee) {
        return RestrictionPolicyEngine.triggers(input(true, behavioural, route, customer, employee));
    }

    private static Input input(boolean enforced, boolean behavioural, AuthorizationDecision route,
                               Subject customer, Subject employee) {
        return new Input(enforced, behavioural, route, customer, employee, MANAGER, HIGH,
                behavioural ? "returna-behaviour-v1.1" : null, "returna-exposure-v1", "CAD");
    }

    private static Subject customer(long id, Integer score, String band, boolean exceeded) {
        return new Subject(id, score, band, money(exceeded ? "1000.01" : "10.00"), money("1000.00"), exceeded);
    }

    private static Subject employee(long id, Integer score, String band, boolean exceeded) {
        return new Subject(id, score, band, money(exceeded ? "2000.01" : "10.00"), money("2000.00"), exceeded);
    }

    private static BigDecimal money(String value) {
        return new BigDecimal(value);
    }

    private static List<RestrictionScope> scopes(List<Trigger> triggers) {
        return triggers.stream().map(Trigger::scope).toList();
    }

    private static String cause(Throwable failure) {
        StringBuilder text = new StringBuilder();
        Throwable current = failure;
        while (current != null) {
            if (current.getMessage() != null) {
                text.append(current.getMessage()).append('\n');
            }
            current = current.getCause();
        }
        return text.toString();
    }
}
