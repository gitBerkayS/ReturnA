package com.returna.oraclepossim.service;

import com.returna.oraclepossim.model.TransactionStatus;

public final class ReturnStatePolicy {

    private ReturnStatePolicy() {
    }

    public static boolean canEditItems(TransactionStatus status) {
        return status == TransactionStatus.IN_PROGRESS || status == TransactionStatus.READY_FOR_TENDER;
    }

    public static boolean canSelectTender(TransactionStatus status) {
        return status == TransactionStatus.READY_FOR_TENDER;
    }

    public static boolean canComplete(TransactionStatus status) {
        return status == TransactionStatus.READY_FOR_TENDER;
    }
}
