package com.returna.oraclepossim.authorization.returna;

import java.util.List;

public record ReturnaEvaluationResponse(
        Long returnId,
        Long version,
        Integer score,
        String level,
        String decision,
        String policyVersion,
        List<Reason> reasons
) {
    public record Reason(String code, Integer points, String detail) {
    }
}
