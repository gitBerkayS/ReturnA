package com.returna.oraclepossim.service.behaviour;

import com.returna.oraclepossim.model.activity.ActivityEvent;
import com.returna.oraclepossim.model.activity.ActivityEventType;
import com.returna.oraclepossim.model.activity.ActivityOutcome;
import com.returna.oraclepossim.model.catalog.ReturnRiskCategory;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.model.transaction.RetailTransactionLine;
import com.returna.oraclepossim.model.transaction.TenderType;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.model.transaction.TransactionType;
import com.returna.oraclepossim.repository.activity.ActivityEventRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.service.behaviour.BehaviourInput.Attempt;
import com.returna.oraclepossim.service.returns.RefundCalculator;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class BehaviourFactsAssembler {

    private static final List<ActivityEventType> SUPPORTING = List.of(
            ActivityEventType.AUTHORIZATION_DECIDED,
            ActivityEventType.MANAGER_DECIDED,
            ActivityEventType.RETURN_TENDER_SELECTED);

    private final RetailTransactionRepository transactions;
    private final ActivityEventRepository activityEvents;

    public BehaviourFactsAssembler(RetailTransactionRepository transactions, ActivityEventRepository activityEvents) {
        this.transactions = transactions;
        this.activityEvents = activityEvents;
    }

    public BehaviourInput assemble(RetailTransaction current, Instant evaluatedAt, ZoneId zone) {
        Long customerId = current.getCustomer() == null ? null : current.getCustomer().getId();
        long openerId = current.getEmployee().getId();
        Map<Long, RetailTransaction> returns = new LinkedHashMap<>();
        returns.put(current.getId(), current);
        if (customerId != null) {
            for (RetailTransaction candidate : transactions.findByCustomerIdAndType(customerId, TransactionType.RETURN)) {
                returns.putIfAbsent(candidate.getId(), candidate);
            }
        }
        for (RetailTransaction candidate : transactions.findByEmployeeIdAndType(openerId, TransactionType.RETURN)) {
            returns.putIfAbsent(candidate.getId(), candidate);
        }
        List<Long> ids = List.copyOf(returns.keySet());
        Map<Long, List<ActivityEvent>> events = new HashMap<>();
        if (!ids.isEmpty()) {
            for (ActivityEvent event : activityEvents.findByReturnTransactionIdIn(ids)) {
                Long returnId = event.getReturnTransaction().getId();
                events.computeIfAbsent(returnId, key -> new ArrayList<>()).add(event);
            }
        }
        List<Attempt> attempts = new ArrayList<>();
        for (RetailTransaction candidate : returns.values()) {
            boolean currentCandidate = candidate.getId().equals(current.getId());
            BehaviourAttemptStatus status = status(candidate.getStatus(), currentCandidate);
            if (status == null) {
                continue;
            }
            Long candidateCustomer = candidate.getCustomer() == null ? null : candidate.getCustomer().getId();
            long candidateOpener = candidate.getEmployee().getId();
            List<ActivityEvent> candidateEvents = events.getOrDefault(candidate.getId(), List.of());
            Instant evidence = evidenceFor(candidate, status, candidateEvents, currentCandidate, evaluatedAt);
            if (evidence == null) {
                continue;
            }
            attempts.add(attempt(candidate, status, candidateCustomer, candidateOpener, candidateEvents, evidence));
        }
        return new BehaviourInput(evaluatedAt, zone, current.getId(), customerId, openerId, attempts, List.of());
    }

    private static Attempt attempt(RetailTransaction candidate, BehaviourAttemptStatus status, Long customerId,
                                   long openerId, List<ActivityEvent> events, Instant evidence) {
        RetailTransaction sale = candidate.getOriginalTransaction();
        List<String> skus = new ArrayList<>();
        boolean opened = false;
        boolean damaged = false;
        boolean wrongItem = false;
        boolean highRisk = false;
        for (RetailTransactionLine line : candidate.getLines()) {
            if (line.getProduct() != null && line.getProduct().getSku() != null) {
                skus.add(line.getProduct().getSku());
            }
            if ("OPENED".equals(line.getCondition()) || "USED".equals(line.getCondition())) {
                opened = true;
            }
            if ("DAMAGED".equals(line.getCondition()) || "DAMAGED".equals(line.getReason())) {
                damaged = true;
            }
            if ("WRONG_ITEM".equals(line.getReason())) {
                wrongItem = true;
            }
            if (line.getProduct() != null && line.getProduct().getReturnRiskCategory() == ReturnRiskCategory.HIGH) {
                highRisk = true;
            }
        }
        BigDecimal amount = RefundCalculator.total(candidate.getLines());
        return new Attempt(
                candidate.getId(),
                customerId,
                openerId,
                sale == null ? null : sale.getId(),
                evidence,
                status,
                amount,
                firstTender(sale),
                firstTender(candidate),
                skus,
                supportingEvents(events),
                opened,
                damaged,
                wrongItem,
                highRisk,
                sale == null ? null : sale.getOccurredAt(),
                candidate.getOccurredAt());
    }

    /**
     * The candidate has no authorization outcome yet, so its evidence instant is the evaluation
     * instant. That choice is the same whether the decision later approves or holds the return.
     * Other attempts keep the authorization-decision instant. A missing instant is omitted.
     * It is not filled in, and it is not a behavioural point.
     */
    private static Instant evidenceFor(RetailTransaction candidate, BehaviourAttemptStatus status,
                                       List<ActivityEvent> events, boolean currentCandidate, Instant evaluatedAt) {
        if (status == BehaviourAttemptStatus.CANDIDATE) {
            return evaluatedAt;
        }
        Instant evidence = evidenceAt(candidate, status, events);
        if (evidence == null && currentCandidate) {
            return evaluatedAt;
        }
        return evidence;
    }

    /**
     * Window time is the authorization decision. A later manager approval settles the refund
     * and must not move that instant. A manager denial is a different fact: the attempt becomes
     * a denial at the manager decision, which is the only time {@code DENIED_RETRY} may use.
     * Missing instants are left missing. They are not rewritten to the evaluation time, and a
     * future instant is left in the future so the scorer can exclude it.
     */
    private static Instant evidenceAt(RetailTransaction candidate, BehaviourAttemptStatus status,
                                      List<ActivityEvent> events) {
        if (status == BehaviourAttemptStatus.DENIED) {
            Instant deniedAt = latest(events, ActivityEventType.MANAGER_DECIDED, ActivityOutcome.DENIED);
            if (deniedAt != null) {
                return deniedAt;
            }
        }
        Instant authorization = latest(events, ActivityEventType.AUTHORIZATION_DECIDED, null);
        if (authorization != null) {
            return authorization;
        }
        return candidate.getOccurredAt();
    }

    private static Instant latest(List<ActivityEvent> events, ActivityEventType type, ActivityOutcome outcome) {
        return events.stream()
                .filter(event -> event.getType() == type)
                .filter(event -> outcome == null || event.getOutcome() == outcome)
                .map(ActivityEvent::getOccurredAt)
                .filter(instant -> instant != null)
                .max(Comparator.naturalOrder())
                .orElse(null);
    }

    private static List<String> supportingEvents(List<ActivityEvent> events) {
        return events.stream()
                .filter(event -> SUPPORTING.contains(event.getType()))
                .sorted(Comparator.comparing(ActivityEvent::getOccurredAt, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(event -> event.getId() == null ? Long.MAX_VALUE : event.getId()))
                .map(ActivityEvent::getEventId)
                .toList();
    }

    private static TenderType firstTender(RetailTransaction transaction) {
        if (transaction == null || transaction.getTenderLines().isEmpty()) {
            return null;
        }
        return transaction.getTenderLines().get(0).getType();
    }

    /**
     * Another return still in {@code PENDING_AUTHORIZATION} is not evidence yet. The lock order
     * makes that return wait until this decision commits, so it is scored on its own turn.
     */
    private static BehaviourAttemptStatus status(TransactionStatus status, boolean currentCandidate) {
        return switch (status) {
            case COMPLETED -> BehaviourAttemptStatus.COMPLETED;
            case PENDING_MANAGER -> BehaviourAttemptStatus.PENDING_MANAGER;
            case DENIED -> BehaviourAttemptStatus.DENIED;
            case PENDING_AUTHORIZATION -> currentCandidate ? BehaviourAttemptStatus.CANDIDATE : null;
            default -> null;
        };
    }

}
