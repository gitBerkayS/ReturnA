package com.returna.agent.dto;

import java.math.BigDecimal;

public record EvaluationHistory(
        int customerCompletedReturnCount90d,
        int customerSameSkuReturnCount,
        int customerPriorRefundCount,
        BigDecimal customerMedianRefund,
        int cashierCompletedReturnsToday
) {
}
