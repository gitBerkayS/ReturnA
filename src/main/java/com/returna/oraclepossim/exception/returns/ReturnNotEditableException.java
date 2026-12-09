package com.returna.oraclepossim.exception.returns;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.CONFLICT)
public class ReturnNotEditableException extends RuntimeException {

    public ReturnNotEditableException(String message) {
        super(message);
    }
}
