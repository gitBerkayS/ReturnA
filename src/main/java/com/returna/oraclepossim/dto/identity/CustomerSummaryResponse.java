package com.returna.oraclepossim.dto.identity;

public record CustomerSummaryResponse(
        Long customerId,
        String name,
        String email,
        String phone
) {
}
