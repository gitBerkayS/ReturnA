package com.returna.oraclepossim.service.posevent;

import com.returna.oraclepossim.dto.posevent.PosEventActorResponse;
import com.returna.oraclepossim.dto.posevent.PosEventIntentResponse;
import com.returna.oraclepossim.dto.posevent.PosEventReceiptResponse;
import com.returna.oraclepossim.dto.posevent.PosEventRegisterResponse;
import com.returna.oraclepossim.dto.posevent.PosEventReportedIdentity;
import com.returna.oraclepossim.dto.posevent.PosEventView;
import com.returna.oraclepossim.model.posevent.PosEvent;
import com.returna.oraclepossim.model.posevent.PosEventConfirmedItem;
import com.returna.oraclepossim.model.posevent.PosEventNamedField;
import com.returna.oraclepossim.model.posevent.PosEventRelatedTransaction;
import com.returna.oraclepossim.model.transaction.RetailTransaction;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class PosEventViews {

    static final String CLIENT_REPORTED = "CLIENT_REPORTED";

    private PosEventViews() {
    }

    static PosEventReceiptResponse receipt(PosEvent event, boolean duplicate) {
        return new PosEventReceiptResponse(
                event.getId(),
                event.getEventId(),
                event.getEventName(),
                event.getReceivedAt(),
                duplicate,
                true,
                actor(event));
    }

    static PosEventView view(PosEvent event) {
        RetailTransaction returnTx = event.getReturnTransaction();
        RetailTransaction sale = event.getSaleTransaction();
        return new PosEventView(
                event.getId(),
                event.getEventId(),
                event.getEventName(),
                CLIENT_REPORTED,
                event.getOccurredAt(),
                event.getReceivedAt(),
                event.getEventSequence(),
                event.getReturnSessionId(),
                event.getReturnSequence(),
                event.getTransactionId(),
                returnTx == null ? null : returnTx.getId(),
                sale == null ? null : sale.getId(),
                actor(event),
                new PosEventReportedIdentity(
                        event.getOperatorId(),
                        event.getApprovingUserId(),
                        event.getReportedActorRole(),
                        event.getReportedIdentitySource()),
                new PosEventRegisterResponse(
                        event.getOrganizationId(),
                        event.getStoreId(),
                        event.getWorkstationId(),
                        event.getBusinessDate(),
                        event.getTillId(),
                        event.getTransSeq()),
                new PosEventIntentResponse(event.getIntentAction(), event.getEntryMethod()),
                event.getScreen(),
                event.getSource(),
                event.isClientPersisted(),
                details(event));
    }

    private static PosEventActorResponse actor(PosEvent event) {
        return new PosEventActorResponse(
                event.getActorEmployee().getId(),
                event.getActorUsername(),
                event.getActorEmployeeRole().name(),
                "session");
    }

    private static Map<String, Object> details(PosEvent event) {
        Map<String, Object> columns = new LinkedHashMap<>(event.getDetail().columns());
        Map<String, Object> details = new LinkedHashMap<>();
        Object controlId = columns.remove("control_id");
        Object controlLabel = columns.remove("control_label");
        if (controlId != null || controlLabel != null) {
            Map<String, Object> control = new LinkedHashMap<>();
            control.put("controlId", controlId);
            control.put("label", controlLabel);
            details.put("control", control);
        }
        for (Map.Entry<String, Object> entry : columns.entrySet()) {
            details.put(PosEventCatalog.jsonName(entry.getKey()), entry.getValue());
        }
        List<String> criteria = new ArrayList<>();
        List<String> present = new ArrayList<>();
        for (PosEventNamedField field : event.getNamedFields()) {
            if ("criteria_fields".equals(field.getListName())) {
                criteria.add(field.getFieldName());
            } else if ("fields_present".equals(field.getListName())) {
                present.add(field.getFieldName());
            }
        }
        if (includesList(event, "criteria_fields")) {
            details.put("criteriaFields", criteria);
        }
        if (includesList(event, "fields_present")) {
            details.put("fieldsPresent", present);
        }
        if (!event.getConfirmedItems().isEmpty()) {
            List<Map<String, Object>> items = new ArrayList<>();
            for (PosEventConfirmedItem item : event.getConfirmedItems()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("itemId", item.getItemId());
                row.put("quantity", item.getQuantity());
                items.add(row);
            }
            details.put("items", items);
        }
        if (!event.getRelatedTransactions().isEmpty()) {
            details.put("relatedTransactionIds", event.getRelatedTransactions().stream()
                    .map(PosEventRelatedTransaction::getRelatedTransactionId)
                    .toList());
        }
        return details;
    }

    private static boolean includesList(PosEvent event, String listName) {
        PosEventCatalog.Spec spec = PosEventCatalog.spec(event.getEventName());
        return spec != null && spec.fields().stream().anyMatch(field -> listName.equals(field.listName()));
    }
}
