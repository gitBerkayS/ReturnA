package com.returna.oraclepossim.dto.identity;

import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.model.transaction.TransactionType;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record CustomerTransactionResponse(
        Long transactionId,
        TransactionType type,
        TransactionStatus status,
        String receiptNumber,
        String storeId,
        String registerId,
        LocalDate businessDate,
        Instant occurredAt,
        Instant settledAt,
        Long originalTransactionId,
        List<CustomerTransactionLineResponse> items
) {
}
