package com.returna.oraclepossim.service.restriction;

/**
 * Persistent scope restrictions are separate from behavioural shadow mode and from
 * transaction-level behavioural enforcement.
 * {@link #OFF} is the default: nothing is stored and nothing is blocked.
 * {@link #ENFORCE} stores a qualifying restriction and blocks later risk-bearing operations.
 */
public enum RestrictionEnforcement {
    OFF,
    ENFORCE
}
