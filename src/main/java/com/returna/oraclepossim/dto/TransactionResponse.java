package com.returna.oraclepossim.dto;

import com.returna.oraclepossim.model.TransactionStatus;
import com.returna.oraclepossim.model.TransactionType;

import java.time.LocalDate;
import java.util.List;

public record TransactionResponse(
        Long transactionId,
        String receiptNumber,
        TransactionType type,
        TransactionStatus status,
        String storeId,
        String registerId,
        LocalDate businessDate,
        List<TransactionLineResponse> items
) {
}
