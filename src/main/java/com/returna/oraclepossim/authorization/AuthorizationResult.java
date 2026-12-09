package com.returna.oraclepossim.authorization;

public record AuthorizationResult(
        AuthorizationDecision decision,
        String message,
        AssessmentPayload assessment
) {
    public AuthorizationResult(AuthorizationDecision decision, String message) {
        this(decision, message, null);
    }
}
