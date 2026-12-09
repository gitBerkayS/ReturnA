package com.returna.agent.dto;

import java.math.BigDecimal;

public record EvaluationLine(
        Long returnLineId,
        Long originalSaleLineId,
        String sku,
        BigDecimal quantity,
        BigDecimal actualUnitPrice,
        BigDecimal currentPrice,
        BigDecimal lineRefundAmount,
        String reasonCode,
        String condition,
        String returnRiskCategory
) {
}
