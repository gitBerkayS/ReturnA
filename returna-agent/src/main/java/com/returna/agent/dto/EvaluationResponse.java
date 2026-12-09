package com.returna.agent.dto;

import java.util.List;

public record EvaluationResponse(
        Long returnId,
        Long version,
        int score,
        String level,
        String decision,
        String policyVersion,
        List<Reason> reasons
) {
    public record Reason(String code, int points, String detail) {
    }
}
