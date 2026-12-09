package com.returna.oraclepossim.dto.restriction;

import java.math.BigDecimal;

/**
 * A manager decision for one restriction cycle. The scope, subject, cycle, and action sequence
 * must name the row the caller read. A stale cycle or a stale sequence is rejected.
 */
public record RestrictionDecisionRequest(
        String decision,
        String scope,
        Long subjectId,
        Integer cycle,
        String justification,
        BigDecimal authorizedAmount,
        Integer actionSequence
) {
}
