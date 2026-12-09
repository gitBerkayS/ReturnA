package com.returna.oraclepossim.dto.restriction;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Manager read of one scope. It does not include behavioural points, exposure amounts, or the
 * evidence JSON. Grant amounts are the operational limit, not the fraud exposure.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record RestrictionStatusResponse(
        boolean restricted,
        Long restrictionId,
        String scope,
        long subjectId,
        String state,
        String reason,
        boolean managerApprovalRequired,
        boolean retryable,
        String policyVersion,
        Instant createdAt,
        Integer cycle,
        boolean canProceed,
        String decision,
        BigDecimal authorizedAmount,
        BigDecimal remainingAmount,
        Instant authorizedAt,
        Instant expiresAt,
        String authorizedBy,
        String justification,
        Integer actionSequence
) {
}
