package com.returna.oraclepossim.model.restriction;

/**
 * One row per scope. {@link #ACTIVE} blocks risk-bearing work. {@link #AUTHORIZED} is an explicit
 * resumption grant for that cycle. A lower score or an expired exposure window does not enter
 * {@link #AUTHORIZED}. An expired or exhausted grant blocks again without deleting the row.
 */
public enum RestrictionState {
    ACTIVE,
    AUTHORIZED
}
