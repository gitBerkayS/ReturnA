package com.returna.oraclepossim.dto.posevent;

import java.time.LocalDate;

public record PosEventRegisterResponse(
        String organizationId,
        String storeId,
        String workstationId,
        LocalDate businessDate,
        String tillId,
        Integer transSeq
) {
}
