package com.returna.oraclepossim.dto.exposure;

public record StopLossConflictResponse(
        int status,
        String message,
        String code,
        EnforcementResponse enforcement
) {
}
