package com.returna.oraclepossim.service.restriction;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuthorizationCoverageTest {

    @Test
    void aGrantCoversTheSameReasonAndNotAStricterOne() {
        assertTrue(AuthorizationCoverage.covers(
                RestrictionReasons.STOP_LOSS, RestrictionReasons.STOP_LOSS));
        assertTrue(AuthorizationCoverage.covers(
                RestrictionReasons.BEHAVIOUR_AND_STOP_LOSS, RestrictionReasons.STOP_LOSS));
        assertTrue(AuthorizationCoverage.covers(
                RestrictionReasons.BEHAVIOUR_AND_STOP_LOSS, RestrictionReasons.BEHAVIOUR_HIGH_PRIORITY));
        assertTrue(AuthorizationCoverage.covers(
                RestrictionReasons.BEHAVIOUR_HIGH_PRIORITY, RestrictionReasons.BEHAVIOUR_MANAGER_THRESHOLD));

        assertFalse(AuthorizationCoverage.covers(
                RestrictionReasons.STOP_LOSS, RestrictionReasons.BEHAVIOUR_MANAGER_THRESHOLD));
        assertFalse(AuthorizationCoverage.covers(
                RestrictionReasons.BEHAVIOUR_MANAGER_THRESHOLD, RestrictionReasons.BEHAVIOUR_HIGH_PRIORITY));
        assertFalse(AuthorizationCoverage.covers(
                RestrictionReasons.BEHAVIOUR_HIGH_PRIORITY, RestrictionReasons.STOP_LOSS));
        assertFalse(AuthorizationCoverage.covers(
                RestrictionReasons.BEHAVIOUR_MANAGER_THRESHOLD, RestrictionReasons.BEHAVIOUR_AND_STOP_LOSS));
        assertFalse(AuthorizationCoverage.covers(null, RestrictionReasons.STOP_LOSS));
    }
}
