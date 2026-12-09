package com.returna.oraclepossim.exception;

import com.returna.oraclepossim.dto.exposure.StopLossConflictResponse;
import com.returna.oraclepossim.dto.restriction.ScopeRestrictedResponse;
import com.returna.oraclepossim.exception.decision.OperationalDecisionException;
import com.returna.oraclepossim.exception.identity.CustomerNotFoundException;
import com.returna.oraclepossim.exception.exposure.FinancialHoldException;
import com.returna.oraclepossim.exception.restriction.ScopeRestrictedException;
import com.returna.oraclepossim.exception.returns.AuthorizationRouteException;
import com.returna.oraclepossim.exception.returns.ReturnCompletionException;
import com.returna.oraclepossim.service.exposure.ExposureService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.LinkedHashMap;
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

    @ExceptionHandler(ReturnCompletionException.class)
    public ResponseEntity<Map<String, Object>> completion(ReturnCompletionException ex, HttpServletRequest request) {
        return error(HttpStatus.CONFLICT, ex.getMessage(), request);
    }

    @ExceptionHandler(RequestValidationException.class)
    public ResponseEntity<Map<String, Object>> invalid(RequestValidationException ex, HttpServletRequest request) {
        return error(HttpStatus.BAD_REQUEST, ex.getMessage(), request);
    }

    @ExceptionHandler(CustomerNotFoundException.class)
    public ResponseEntity<Map<String, Object>> missingCustomer(CustomerNotFoundException ex, HttpServletRequest request) {
        return error(HttpStatus.NOT_FOUND, ex.getMessage(), request);
    }

    @ExceptionHandler(OperationalDecisionException.class)
    public ResponseEntity<Map<String, Object>> operational(OperationalDecisionException ex, HttpServletRequest request) {
        return coded(HttpStatus.INTERNAL_SERVER_ERROR, ex.reason(), ex.getMessage(), request);
    }

    @ExceptionHandler(AuthorizationRouteException.class)
    public ResponseEntity<Map<String, Object>> route(AuthorizationRouteException ex, HttpServletRequest request) {
        return coded(HttpStatus.INTERNAL_SERVER_ERROR, AuthorizationRouteException.CODE, ex.getMessage(), request);
    }

    @ExceptionHandler(ScopeRestrictedException.class)
    public ResponseEntity<ScopeRestrictedResponse> restricted(ScopeRestrictedException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ScopeRestrictedResponse(
                        HttpStatus.CONFLICT.value(),
                        "SCOPE_RESTRICTED",
                        ex.getMessage(),
                        true,
                        false,
                        ex.getScope().name(),
                        ex.getState().name(),
                        ex.visibleId()));
    }

    private static ResponseEntity<Map<String, Object>> error(HttpStatus status, String message,
                                                             HttpServletRequest request) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", status.value());
        body.put("error", status.getReasonPhrase());
        body.put("message", message);
        body.put("path", request.getRequestURI());
        return ResponseEntity.status(status).body(body);
    }

    private static ResponseEntity<Map<String, Object>> coded(HttpStatus status, String code, String message,
                                                             HttpServletRequest request) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", status.value());
        body.put("error", status.getReasonPhrase());
        body.put("code", code);
        body.put("message", message);
        body.put("path", request.getRequestURI());
        return ResponseEntity.status(status).body(body);
    }
}
