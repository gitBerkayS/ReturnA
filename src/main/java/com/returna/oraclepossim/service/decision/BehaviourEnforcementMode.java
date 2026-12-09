package com.returna.oraclepossim.service.decision;

/**
 * How the behavioural score participates in settlement.
 * {@link #SHADOW} stores the score after the refund transaction commits and does not change it.
 * {@link #ENFORCE} scores the candidate inside the settlement transaction and can hold that return.
 */
public enum BehaviourEnforcementMode {
    SHADOW,
    ENFORCE
}
