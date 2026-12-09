package com.returna.oraclepossim.dto.transaction;

import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.model.transaction.TransactionType;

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
        List<TransactionLineResponse> items,
        Long customerId
) {
    public TransactionResponse(
            Long transactionId,
            String receiptNumber,
            TransactionType type,
            TransactionStatus status,
            String storeId,
            String registerId,
            LocalDate businessDate,
            List<TransactionLineResponse> items) {
        this(transactionId, receiptNumber, type, status, storeId, registerId, businessDate, items, null);
    }
}
