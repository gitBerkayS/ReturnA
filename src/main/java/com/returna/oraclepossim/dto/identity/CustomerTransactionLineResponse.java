package com.returna.oraclepossim.dto.identity;

import java.math.BigDecimal;

public record CustomerTransactionLineResponse(
        Long lineId,
        String sku,
        String description,
        BigDecimal quantity,
        BigDecimal actualUnitPrice,
        Long originalSaleLineId
) {
}
