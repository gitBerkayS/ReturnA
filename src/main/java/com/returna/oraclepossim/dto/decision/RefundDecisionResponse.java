package com.returna.oraclepossim.dto.decision;

import com.returna.oraclepossim.dto.exposure.EnforcementResponse;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * The backend's settlement decision. {@code assessment} remains the authorization route's own
 * score. This object is the outcome after route, exposure, and behaviour were combined.
 */
public record RefundDecisionResponse(
        String outcome,
        String governingReason,
        List<String> reasonCodes,
        String mode,
        boolean behaviourApplied,
        String behaviourRecommendation,
        Integer transactionScore,
        Integer customerScore,
        Integer employeeScore,
        String behaviourPolicyVersion,
        String exposurePolicyVersion,
        String authorizationPolicyVersion,
        String route,
        int elevatedAt,
        int managerAt,
        int highPriorityAt,
        boolean managerReviewRequired,
        String reviewPriority,
        Instant decidedAt,
        String currency,
        BigDecimal amount,
        boolean exposureExceeded,
        List<EnforcementResponse.Scope> exposureScopes
) {
}
