package com.returna.oraclepossim.exception.identity;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.NOT_FOUND)
public class CustomerNotFoundException extends RuntimeException {

    public CustomerNotFoundException(long customerId) {
        super("Customer " + customerId + " was not found");
    }

    public CustomerNotFoundException() {
        super("Customer was not found");
    }
}
