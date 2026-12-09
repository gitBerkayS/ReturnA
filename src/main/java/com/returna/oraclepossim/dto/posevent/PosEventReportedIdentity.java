package com.returna.oraclepossim.dto.posevent;

public record PosEventReportedIdentity(
        String operatorId,
        String approvingUserId,
        String actorRole,
        String identitySource
) {
}
