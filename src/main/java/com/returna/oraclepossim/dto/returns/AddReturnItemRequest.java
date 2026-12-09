package com.returna.oraclepossim.dto.returns;

import java.math.BigDecimal;

public record AddReturnItemRequest(
        Long originalSaleLineId,
        BigDecimal quantity,
        String reasonCode,
        String condition,
        BigDecimal actualUnitPrice,
        BigDecimal refundTotal,
        String sku
) {
    public AddReturnItemRequest(Long originalSaleLineId, BigDecimal quantity, String reasonCode,
                                String condition, BigDecimal actualUnitPrice, BigDecimal refundTotal) {
        this(originalSaleLineId, quantity, reasonCode, condition, actualUnitPrice, refundTotal, null);
    }
}
