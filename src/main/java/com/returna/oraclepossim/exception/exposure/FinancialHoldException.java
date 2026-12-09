package com.returna.oraclepossim.exception.exposure;

import com.returna.oraclepossim.dto.exposure.EnforcementResponse;

/**
 * A later {@code complete} on a return already held for stop-loss. The refund stays unsettled.
 */
public class FinancialHoldException extends RuntimeException {

    private final EnforcementResponse enforcement;

    public FinancialHoldException(String message, EnforcementResponse enforcement) {
        super(message);
        this.enforcement = enforcement;
    }

    public EnforcementResponse getEnforcement() {
        return enforcement;
    }
}
