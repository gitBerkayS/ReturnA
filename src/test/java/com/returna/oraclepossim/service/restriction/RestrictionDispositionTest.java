package com.returna.oraclepossim.service.restriction;

import com.returna.oraclepossim.model.restriction.OperationalRestriction;
import com.returna.oraclepossim.model.restriction.RestrictionScope;
import com.returna.oraclepossim.model.restriction.RestrictionState;
import com.returna.oraclepossim.service.restriction.RestrictionDisposition.ScopeCheck;
import com.returna.oraclepossim.service.restriction.RestrictionPolicyEngine.Trigger;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RestrictionDispositionTest {

    private static final Instant NOW = Instant.parse("2026-12-08T15:00:00Z");

    @Test
    void anActiveRowIsKeptAndACoveredGrantDoesNotOpenAnotherCycle() {
        OperationalRestriction active = row(RestrictionReasons.STOP_LOSS);
        Trigger again = trigger(RestrictionReasons.STOP_LOSS, true);

        RestrictionPlan plan = RestrictionDisposition.evaluate(
                List.of(new ScopeCheck(RestrictionScope.CUSTOMER, 4, active)),
                List.of(again), new BigDecimal("10.00"), NOW);

        assertTrue(plan.blocksSettlement());
        assertTrue(plan.existingBlock());
        assertTrue(plan.creates().isEmpty());
        assertTrue(plan.reactivations().isEmpty());
        assertEquals(RestrictionState.ACTIVE, active.getState());
        assertEquals(1, active.getCycle());
    }

    @Test
    void aLiveGrantCoversTheSameReasonAndADifferentReasonStartsTheNextCycle() {
        OperationalRestriction granted = row(RestrictionReasons.BEHAVIOUR_MANAGER_THRESHOLD);
        granted.grant(new BigDecimal("100.00"), NOW, NOW.plusSeconds(60), null, "reviewed");
        Trigger same = trigger(RestrictionReasons.BEHAVIOUR_MANAGER_THRESHOLD, false);
        Trigger stricter = trigger(RestrictionReasons.BEHAVIOUR_AND_STOP_LOSS, true);

        RestrictionPlan covered = RestrictionDisposition.evaluate(
                List.of(new ScopeCheck(RestrictionScope.CUSTOMER, 4, granted)),
                List.of(same), new BigDecimal("40.00"), NOW);
        assertFalse(covered.blocksSettlement());
        assertTrue(covered.stopLossCovered());
        assertTrue(covered.reactivations().isEmpty());

        RestrictionPlan reactivated = RestrictionDisposition.evaluate(
                List.of(new ScopeCheck(RestrictionScope.CUSTOMER, 4, granted)),
                List.of(stricter), new BigDecimal("40.00"), NOW);
        assertTrue(reactivated.blocksSettlement());
        assertFalse(reactivated.existingBlock());
        assertEquals(RestrictionReasons.BEHAVIOUR_AND_STOP_LOSS, reactivated.reactivations().get(0).reason());
    }

    @Test
    void anExhaustedGrantBlocksWithoutAddingCapacityOrANewCycle() {
        OperationalRestriction granted = row(RestrictionReasons.STOP_LOSS);
        granted.grant(new BigDecimal("30.00"), NOW, NOW.plusSeconds(60), null, "reviewed");
        granted.consume(new BigDecimal("30.00"));

        RestrictionPlan plan = RestrictionDisposition.evaluate(
                List.of(new ScopeCheck(RestrictionScope.CUSTOMER, 4, granted)),
                List.of(trigger(RestrictionReasons.STOP_LOSS, true)),
                new BigDecimal("10.00"), NOW);

        assertTrue(plan.blocksSettlement());
        assertTrue(plan.existingBlock());
        assertTrue(plan.reactivations().isEmpty());
        assertEquals(0, granted.getRemainingAmount().compareTo(new BigDecimal("0.00")));
        assertEquals(1, granted.getCycle());
    }

    private static OperationalRestriction row(String reason) {
        return new OperationalRestriction(
                RestrictionScope.CUSTOMER, 4, reason, null, null, null, null,
                null, null, false, "CAD", null, "returna-exposure-v1",
                "returna-restriction-v1", 40, 70, NOW);
    }

    private static Trigger trigger(String reason, boolean exceeded) {
        return new Trigger(
                RestrictionScope.CUSTOMER, 4, reason, null, null,
                new BigDecimal("10.00"), new BigDecimal("1000.00"), exceeded,
                "CAD", null, "returna-exposure-v1", 40, 70);
    }
}
