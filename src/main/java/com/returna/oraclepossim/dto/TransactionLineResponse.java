package com.returna.oraclepossim.dto;

import java.math.BigDecimal;

public record TransactionLineResponse(
        Long lineId,
        String sku,
        String description,
        BigDecimal quantity,
        BigDecimal actualUnitPrice
) {
}
