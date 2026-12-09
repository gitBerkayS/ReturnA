package com.returna.oraclepossim.authorization;

import java.math.BigDecimal;

public record ReturnLineContext(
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
