package com.returna.oraclepossim.exception.returns;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.CONFLICT)
public class SaleNotReturnableException extends RuntimeException {

    public SaleNotReturnableException(String message) {
        super(message);
    }
}
