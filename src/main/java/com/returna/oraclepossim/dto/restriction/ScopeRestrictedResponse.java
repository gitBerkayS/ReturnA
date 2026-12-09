package com.returna.oraclepossim.dto.restriction;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Machine-readable block. {@code restrictionId} is present for a manager and omitted for a cashier.
 * Scores, exposure amounts, and other subjects are not included.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ScopeRestrictedResponse(
        int status,
        String code,
        String message,
        boolean managerApprovalRequired,
        boolean retryable,
        String scope,
        String state,
        Long restrictionId
) {
}
