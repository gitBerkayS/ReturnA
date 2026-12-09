package com.returna.oraclepossim.exception;

import com.returna.oraclepossim.dto.exposure.StopLossConflictResponse;
import com.returna.oraclepossim.exception.exposure.FinancialHoldException;
import com.returna.oraclepossim.service.exposure.ExposureService;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<Map<String, String>> conflict(OptimisticLockingFailureException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Map.of("message", "The return was updated by another request. Load it again and retry."));
    }

    @ExceptionHandler(FinancialHoldException.class)
    public ResponseEntity<StopLossConflictResponse> stopLoss(FinancialHoldException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new StopLossConflictResponse(
                        HttpStatus.CONFLICT.value(),
                        ex.getMessage(),
                        ExposureService.STOP_LOSS,
                        ex.getEnforcement()));
    }
}
