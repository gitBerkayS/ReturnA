package com.returna.oraclepossim.exception.returns;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.CONFLICT)
public class ReturnCompletionException extends RuntimeException {

    public ReturnCompletionException(String message) {
        super(message);
    }
}
