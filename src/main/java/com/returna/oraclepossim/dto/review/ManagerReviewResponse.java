package com.returna.oraclepossim.dto.review;

import java.time.Instant;

public record ManagerReviewResponse(
        String employeeUsername,
        String decision,
        String note,
        Instant decidedAt
) {
}
