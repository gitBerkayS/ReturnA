package com.returna.oraclepossim.exception.restriction;

import com.returna.oraclepossim.model.restriction.OperationalRestriction;
import com.returna.oraclepossim.model.restriction.RestrictionScope;
import com.returna.oraclepossim.model.restriction.RestrictionState;

/**
 * A risk-bearing operation was refused because a customer or employee scope is restricted.
 * The refund is not settled. Retrying without an unlock does not clear it.
 */
public class ScopeRestrictedException extends RuntimeException {

    private final RestrictionScope scope;
    private final RestrictionState state;
    private final Long restrictionId;
    private final boolean identifierVisible;

    public ScopeRestrictedException(OperationalRestriction restriction, boolean identifierVisible) {
        super("Manager approval is required before this operation can continue");
        this.scope = restriction.getScopeType();
        this.state = restriction.getState();
        this.restrictionId = restriction.getId();
        this.identifierVisible = identifierVisible;
    }

    public RestrictionScope getScope() {
        return scope;
    }

    public RestrictionState getState() {
        return state;
    }

    public Long visibleId() {
        return identifierVisible ? restrictionId : null;
    }
}
