package com.returna.oraclepossim.dto.identity;

import com.returna.oraclepossim.model.transaction.TransactionStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record PurchaseLineResponse(
        Long transactionId,
        String receiptNumber,
        LocalDate businessDate,
        Instant occurredAt,
        String storeId,
        String registerId,
        TransactionStatus saleStatus,
        Long lineId,
        String sku,
        String description,
        BigDecimal quantity,
        BigDecimal actualUnitPrice,
        BigDecimal returnedQuantity,
        BigDecimal reservedQuantity,
        BigDecimal pendingQuantity,
        BigDecimal refundableQuantity,
        List<PurchaseReturnResponse> returns
) {
}
