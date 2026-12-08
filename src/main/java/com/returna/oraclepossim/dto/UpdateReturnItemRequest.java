package com.returna.oraclepossim.dto;

import java.math.BigDecimal;

public record UpdateReturnItemRequest(
        BigDecimal quantity,
        String reasonCode,
        String condition,
        BigDecimal actualUnitPrice,
        BigDecimal refundTotal
) {
}
