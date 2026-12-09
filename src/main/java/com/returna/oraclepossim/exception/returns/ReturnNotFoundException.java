package com.returna.oraclepossim.exception.returns;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.NOT_FOUND)
public class ReturnNotFoundException extends RuntimeException {

    public ReturnNotFoundException(Long returnId) {
        super("Return " + returnId + " was not found");
    }
}
