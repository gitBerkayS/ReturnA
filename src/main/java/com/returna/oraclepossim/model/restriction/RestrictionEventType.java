package com.returna.oraclepossim.model.restriction;

/** Append-only history. Rows are not updated when a later cycle or grant is recorded. */
public enum RestrictionEventType {
    CREATED,
    REACTIVATED,
    AUTHORIZED,
    MAINTAINED,
    CONSUMED
}
