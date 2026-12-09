package com.returna.oraclepossim.dto.returns;

import java.math.BigDecimal;

public record ReturnItemResponse(
        Long returnItemId,
        Long originalSaleLineId,
        String sku,
        String description,
        BigDecimal quantity,
        BigDecimal actualUnitPrice,
        BigDecimal lineRefundAmount,
        String reasonCode,
        String condition,
        String priceSource
) {
}
