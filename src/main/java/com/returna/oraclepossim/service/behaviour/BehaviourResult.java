package com.returna.oraclepossim.service.behaviour;

import java.time.Instant;
import java.util.List;

public record BehaviourResult(
        String policyVersion,
        Instant evaluatedAt,
        String zoneId,
        Long customerId,
        long employeeId,
        int transactionScore,
        int transactionRawScore,
        Integer customerScore,
        Integer customerRawScore,
        int employeeScore,
        int employeeRawScore,
        String recommendation,
        String customerRecommendation,
        String employeeRecommendation,
        int elevatedAt,
        int managerAt,
        int highPriorityAt,
        int scopeCap,
        int transactionCap,
        List<BehaviourContributionView> contributions
) {
    public BehaviourResult {
        contributions = contributions == null ? List.of() : List.copyOf(contributions);
    }
}
