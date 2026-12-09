package com.returna.oraclepossim.service.posevent;

import tools.jackson.databind.JsonNode;
import com.returna.oraclepossim.dto.posevent.PosEventBatchResponse;
import com.returna.oraclepossim.dto.posevent.PosEventListResponse;
import com.returna.oraclepossim.dto.posevent.PosEventReceiptResponse;
import com.returna.oraclepossim.dto.posevent.PosEventView;
import com.returna.oraclepossim.exception.RequestValidationException;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.posevent.PosEvent;
import com.returna.oraclepossim.model.posevent.PosEventConfirmedItem;
import com.returna.oraclepossim.model.posevent.PosEventNamedField;
import com.returna.oraclepossim.model.posevent.PosEventRelatedTransaction;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.model.transaction.TransactionType;
import com.returna.oraclepossim.repository.posevent.PosEventRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.service.exposure.ExposureClock;
import com.returna.oraclepossim.service.identity.CurrentEmployee;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;

@Service
public class PosEventService {

    private final PosEventRepository events;
    private final RetailTransactionRepository transactions;
    private final PosEventValidator validator;
    private final CurrentEmployee currentEmployee;
    private final ExposureClock clock;

    public PosEventService(PosEventRepository events, RetailTransactionRepository transactions,
                           PosEventValidator validator, CurrentEmployee currentEmployee, ExposureClock clock) {
        this.events = events;
        this.transactions = transactions;
        this.validator = validator;
        this.currentEmployee = currentEmployee;
        this.clock = clock;
    }

    @Transactional
    public PosEventBatchResponse ingest(JsonNode body) {
        Employee actor = currentEmployee.require();
        List<ParsedPosEvent> parsed = validator.parseBatch(body);
        List<LinkedEvent> linked = new ArrayList<>();
        for (ParsedPosEvent event : parsed) {
            linked.add(new LinkedEvent(event, resolveReturn(event), resolveSale(event)));
        }
        List<PosEventReceiptResponse> receipts = new ArrayList<>();
        for (LinkedEvent item : linked) {
            PosEvent existing = events.findByEventId(item.event().eventId()).orElse(null);
            if (existing != null) {
                if (!existing.getPayloadSha256().equals(item.event().payloadSha256())
                        || !existing.getActorEmployee().getId().equals(actor.getId())) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                            "Event " + item.event().eventId() + " was already stored");
                }
                receipts.add(PosEventViews.receipt(existing, true));
                continue;
            }
            receipts.add(PosEventViews.receipt(store(item, actor), false));
        }
        return new PosEventBatchResponse(PosEventViews.CLIENT_REPORTED, List.copyOf(receipts));
    }

    @Transactional(readOnly = true)
    public PosEventView get(String eventId) {
        requireManager();
        PosEvent event = events.findByEventId(eventId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Event " + eventId + " was not found"));
        return PosEventViews.view(event);
    }

    @Transactional(readOnly = true)
    public PosEventListResponse list(Long returnId, Long saleId, String returnSessionId, String transactionId) {
        requireManager();
        String session = blankToNull(returnSessionId);
        String clientTransaction = blankToNull(transactionId);
        if (returnId == null && saleId == null && session == null && clientTransaction == null) {
            throw new RequestValidationException(
                    "A return, sale, return session, or transaction filter is required");
        }
        Specification<PosEvent> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (returnId != null) {
                predicates.add(cb.equal(root.get("returnTransaction").get("id"), returnId));
            }
            if (saleId != null) {
                predicates.add(cb.equal(root.get("saleTransaction").get("id"), saleId));
            }
            if (session != null) {
                predicates.add(cb.equal(root.get("returnSessionId"), session));
            }
            if (clientTransaction != null) {
                predicates.add(cb.equal(root.get("transactionId"), clientTransaction));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        Sort sort = Sort.by("eventSequence").ascending().and(Sort.by("id").ascending());
        List<PosEvent> rows = events.findAll(spec, PageRequest.of(0, 101, sort)).getContent();
        boolean truncated = rows.size() > 100;
        List<PosEventView> views = rows.stream().limit(100).map(PosEventViews::view).toList();
        return new PosEventListResponse(views, truncated);
    }

    public boolean anyCreated(PosEventBatchResponse response) {
        return response.events().stream().anyMatch(receipt -> !receipt.duplicate());
    }

    private PosEvent store(LinkedEvent item, Employee actor) {
        ParsedPosEvent event = item.event();
        RetailTransaction sale = item.sale();
        if (sale == null && item.returnTransaction() != null) {
            sale = item.returnTransaction().getOriginalTransaction();
        }
        PosEvent row = new PosEvent(
                event.eventName(),
                event.eventId(),
                event.occurredAt(),
                clock.instant(),
                event.sequence(),
                event.returnSessionId(),
                event.returnSequence(),
                event.transactionId(),
                event.operatorId(),
                event.approvingUserId(),
                event.reportedActorRole(),
                event.reportedIdentitySource(),
                event.organizationId(),
                event.storeId(),
                event.workstationId(),
                event.businessDate(),
                event.tillId(),
                event.transSeq(),
                event.intentAction(),
                event.entryMethod(),
                event.screen(),
                "pos",
                event.clientPersisted(),
                event.payloadSha256(),
                actor,
                item.returnTransaction(),
                sale);
        event.columns().forEach(row.getDetail()::put);
        for (ParsedPosEvent.NamedField field : event.namedFields()) {
            row.addNamedField(new PosEventNamedField(field.listName(), field.position(), field.fieldName()));
        }
        for (ParsedPosEvent.ConfirmedItem confirmed : event.items()) {
            row.addConfirmedItem(new PosEventConfirmedItem(
                    confirmed.position(), confirmed.itemId(), confirmed.quantity()));
        }
        int position = 1;
        for (String relatedId : event.relatedTransactionIds()) {
            row.addRelatedTransaction(new PosEventRelatedTransaction(position++, relatedId));
        }
        return events.saveAndFlush(row);
    }

    private RetailTransaction resolveReturn(ParsedPosEvent event) {
        if (event.returnId() == null) {
            return null;
        }
        RetailTransaction transaction = transactions.findById(event.returnId())
                .orElseThrow(() -> new RequestValidationException("Return " + event.returnId() + " was not found"));
        if (transaction.getType() != TransactionType.RETURN) {
            throw new RequestValidationException("Transaction " + event.returnId() + " is not a return");
        }
        return transaction;
    }

    private RetailTransaction resolveSale(ParsedPosEvent event) {
        if (event.saleId() == null) {
            return null;
        }
        RetailTransaction transaction = transactions.findById(event.saleId())
                .orElseThrow(() -> new RequestValidationException("Sale " + event.saleId() + " was not found"));
        if (transaction.getType() != TransactionType.SALE || transaction.getStatus() != TransactionStatus.COMPLETED) {
            throw new RequestValidationException("Transaction " + event.saleId() + " is not a completed sale");
        }
        if (event.returnId() != null) {
            RetailTransaction returnTx = transactions.findById(event.returnId()).orElse(null);
            RetailTransaction linked = returnTx == null ? null : returnTx.getOriginalTransaction();
            if (linked == null || !linked.getId().equals(transaction.getId())) {
                throw new RequestValidationException(
                        "Return " + event.returnId() + " is not linked to sale " + event.saleId());
            }
        }
        return transaction;
    }

    private void requireManager() {
        Employee employee = currentEmployee.require();
        if (employee.getRole() != EmployeeRole.MANAGER) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "A manager must read POS events");
        }
    }

    private static String blankToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value;
    }

    private record LinkedEvent(ParsedPosEvent event, RetailTransaction returnTransaction, RetailTransaction sale) {
    }
}
