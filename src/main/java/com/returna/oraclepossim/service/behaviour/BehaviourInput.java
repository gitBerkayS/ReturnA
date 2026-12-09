package com.returna.oraclepossim.service.behaviour;

import com.returna.oraclepossim.model.transaction.TenderType;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

public record BehaviourInput(
        Instant evaluatedAt,
        ZoneId zone,
        long currentReturnId,
        Long customerId,
        long openerEmployeeId,
        List<Attempt> attempts,
        List<Approval> approvals
) {
    public BehaviourInput {
        if (evaluatedAt == null || zone == null) {
            throw new IllegalArgumentException("evaluatedAt and zone are required");
        }
        attempts = attempts == null ? List.of() : List.copyOf(attempts);
        approvals = approvals == null ? List.of() : List.copyOf(approvals);
    }

    public record Attempt(
            long returnId,
            Long customerId,
            long openerEmployeeId,
            Long originalSaleId,
            Instant decisionAt,
            BehaviourAttemptStatus status,
            BigDecimal amount,
            TenderType saleTender,
            TenderType refundTender,
            List<String> skus,
            List<String> activityEventIds,
            boolean openedOrUsed,
            boolean damaged,
            boolean wrongItem,
            boolean highRiskCategory,
            Instant saleOccurredAt,
            Instant returnOccurredAt
    ) {
        public Attempt {
            if (decisionAt == null || status == null) {
                throw new IllegalArgumentException("decisionAt and status are required");
            }
            skus = skus == null ? List.of() : List.copyOf(skus);
            activityEventIds = activityEventIds == null ? List.of() : List.copyOf(activityEventIds);
        }
    }

    public record Approval(long returnId, Long customerId, long openerEmployeeId, Instant decidedAt) {
    }
}
