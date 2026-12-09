package com.returna.oraclepossim.exception.transaction;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.BAD_REQUEST)
public class MissingReceiptNumberException extends RuntimeException {

    public MissingReceiptNumberException() {
        super("receiptNumber is required");
    }
}
