package com.returna.oraclepossim.dto.posevent;

import java.time.Instant;
import java.util.Map;

public record PosEventView(
        Long id,
        String eventId,
        String event,
        String evidence,
        Instant occurredAt,
        Instant receivedAt,
        long sequence,
        String returnSessionId,
        Integer returnSequence,
        String transactionId,
        Long returnId,
        Long saleId,
        PosEventActorResponse actor,
        PosEventReportedIdentity reported,
        PosEventRegisterResponse register,
        PosEventIntentResponse intent,
        String screen,
        String source,
        boolean clientPersisted,
        Map<String, Object> details
) {
}
