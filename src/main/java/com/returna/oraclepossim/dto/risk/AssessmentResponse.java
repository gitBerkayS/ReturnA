package com.returna.oraclepossim.dto.risk;

import java.util.List;

public record AssessmentResponse(
        int score,
        String level,
        String decision,
        String policyVersion,
        List<ReasonResponse> reasons
) {
}
