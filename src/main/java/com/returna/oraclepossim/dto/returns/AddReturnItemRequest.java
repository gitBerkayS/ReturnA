package com.returna.oraclepossim.dto.returns;

import java.math.BigDecimal;

public record AddReturnItemRequest(
        Long originalSaleLineId,
        BigDecimal quantity,
        String reasonCode,
        String condition,
        BigDecimal actualUnitPrice,
        BigDecimal refundTotal
) {
}
