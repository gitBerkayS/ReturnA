package com.returna.oraclepossim.exception.transaction;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.NOT_FOUND)
public class TransactionNotFoundException extends RuntimeException {

    public TransactionNotFoundException(Long id) {
        super("Transaction " + id + " was not found");
    }

    public TransactionNotFoundException(String receiptNumber) {
        super("No transaction found for receipt " + receiptNumber);
    }
}
