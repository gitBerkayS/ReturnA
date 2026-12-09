package com.returna.oraclepossim.simulation;

/**
 * Label assigned from the scenario narrative before any score is computed.
 * A rule firing is not enough to call a return fraudulent.
 */
public enum GroundTruth {
    LEGITIMATE,
    FRAUDULENT,
    /** The records support more than one reading. Kept out of the confusion matrix. */
    AMBIGUOUS,
    /** Retries, outages, grants, and expiry. Not a fraud label. */
    OPERATIONAL,
    /** A day that mixes roles. Scenario-level matrix skips it; each return keeps its own role. */
    MIXED
}
