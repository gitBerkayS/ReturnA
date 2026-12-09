package com.returna.oraclepossim.model.transaction;

public enum TransactionStatus {
    IN_PROGRESS,
    READY_FOR_TENDER,
    PENDING_AUTHORIZATION,
    PENDING_MANAGER,
    APPROVED,
    DENIED,
    COMPLETED,
    CANCELLED
}
