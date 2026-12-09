package com.returna.oraclepossim.dto.posevent;

import java.time.Instant;

public record PosEventReceiptResponse(
        Long id,
        String eventId,
        String event,
        Instant receivedAt,
        boolean duplicate,
        boolean stored,
        PosEventActorResponse actor
) {
}
