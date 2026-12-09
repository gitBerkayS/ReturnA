package com.returna.oraclepossim.model.restriction;

/**
 * A persistent restriction applies to one customer or the employee who opened the return.
 * The sale's register and store are not scopes. There is no store-wide restriction.
 */
public enum RestrictionScope {
    CUSTOMER,
    EMPLOYEE
}
