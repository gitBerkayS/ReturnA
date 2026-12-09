package com.returna.oraclepossim.service.posevent;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

record ParsedPosEvent(
        String eventName,
        String eventId,
        Instant occurredAt,
        long sequence,
        String returnSessionId,
        Integer returnSequence,
        String transactionId,
        String operatorId,
        String approvingUserId,
        String reportedActorRole,
        String reportedIdentitySource,
        String organizationId,
        String storeId,
        String workstationId,
        LocalDate businessDate,
        String tillId,
        Integer transSeq,
        String intentAction,
        String entryMethod,
        String screen,
        boolean clientPersisted,
        Long returnId,
        Long saleId,
        Map<String, Object> columns,
        List<NamedField> namedFields,
        List<ConfirmedItem> items,
        List<String> relatedTransactionIds,
        String payloadSha256
) {
    record NamedField(String listName, int position, String fieldName) {
    }

    record ConfirmedItem(int position, String itemId, BigDecimal quantity) {
    }
}
