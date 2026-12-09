package com.returna.oraclepossim.exception.transaction;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.CONFLICT)
public class TransactionNotEligibleException extends RuntimeException {

    public TransactionNotEligibleException(Long id) {
        super("Transaction " + id + " is not a completed sale");
    }

    public TransactionNotEligibleException(String receiptNumber) {
        super("Receipt " + receiptNumber + " does not match a completed sale");
    }
}
