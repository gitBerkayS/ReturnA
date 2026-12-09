package com.returna.oraclepossim.service.decision;

import com.returna.oraclepossim.dto.decision.RefundDecisionResponse;
import com.returna.oraclepossim.dto.exposure.EnforcementResponse;
import com.returna.oraclepossim.model.decision.RefundDecision;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@Component
public class RefundDecisionMapper {

    public RefundDecisionResponse toResponse(RefundDecision row) {
        if (row == null) {
            return null;
        }
        List<EnforcementResponse.Scope> scopes = new ArrayList<>(2);
        if (row.getCustomerId() != null) {
            scopes.add(scope("CUSTOMER", row.getCustomerId(), row.getCustomerExposure(), row.getCustomerLimit(),
                    row.getCurrency(), Boolean.TRUE.equals(row.getCustomerExceeded()),
                    row.getCustomerWindowStart(), row.getCustomerWindowEnd(),
                    Boolean.TRUE.equals(row.getCustomerWindowEndInclusive())));
        }
        scopes.add(scope("EMPLOYEE", row.getEmployeeId(), row.getEmployeeExposure(), row.getEmployeeLimit(),
                row.getCurrency(), row.isEmployeeExceeded(),
                row.getEmployeeWindowStart(), row.getEmployeeWindowEnd(), row.isEmployeeWindowEndInclusive()));
        return new RefundDecisionResponse(
                row.getOutcome(),
                row.getGoverningReason(),
                reasonCodes(row.getReasonCodes()),
                row.getMode(),
                row.isBehaviourApplied(),
                row.getBehaviourRecommendation(),
                row.getTransactionScore(),
                row.getCustomerScore(),
                row.getEmployeeScore(),
                row.getBehaviourPolicyVersion(),
                row.getExposurePolicyVersion(),
                row.getAuthorizationPolicyVersion(),
                row.getRouteName(),
                row.getElevatedAt(),
                row.getManagerAt(),
                row.getHighPriorityAt(),
                row.isManagerReviewRequired(),
                row.getReviewPriority(),
                row.getDecidedAt(),
                row.getCurrency(),
                row.getAmount(),
                row.isExposureExceeded(),
                List.copyOf(scopes));
    }

    private static List<String> reasonCodes(String stored) {
        if (stored == null || stored.isBlank()) {
            return List.of();
        }
        return Arrays.stream(stored.split(","))
                .map(String::trim)
                .filter(code -> !code.isEmpty())
                .toList();
    }

    private static EnforcementResponse.Scope scope(String type, Long id, java.math.BigDecimal exposure,
                                                   java.math.BigDecimal limit, String currency, boolean exceeded,
                                                   java.time.Instant windowStart, java.time.Instant windowEnd,
                                                   boolean windowEndInclusive) {
        return new EnforcementResponse.Scope(
                type, id.toString(), exposure, limit, currency, exceeded, windowStart, windowEnd, windowEndInclusive);
    }
}
