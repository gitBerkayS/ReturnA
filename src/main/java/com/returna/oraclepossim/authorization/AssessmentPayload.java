package com.returna.oraclepossim.authorization;

import java.util.List;

public record AssessmentPayload(
        String policyVersion,
        int score,
        String level,
        List<Reason> reasons
) {
    public record Reason(String code, int points, String detail) {
    }
}
