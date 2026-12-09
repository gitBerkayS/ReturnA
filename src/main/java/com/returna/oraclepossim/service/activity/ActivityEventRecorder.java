package com.returna.oraclepossim.service.activity;

import com.returna.oraclepossim.model.activity.ActivityEvent;
import com.returna.oraclepossim.model.activity.ActivityEventType;
import com.returna.oraclepossim.model.activity.ActivityOutcome;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.repository.activity.ActivityEventRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.service.exposure.ExposureClock;
import com.returna.oraclepossim.service.identity.CurrentEmployee;
import com.returna.oraclepossim.service.returns.RefundCalculator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class ActivityEventRecorder {

    static final String ROUTE_FAILED = "ROUTE_FAILED";

    private final ActivityEventRepository events;
    private final RetailTransactionRepository transactions;
    private final CurrentEmployee currentEmployee;
    private final ExposureClock clock;
    private final TransactionTemplate failureTransaction;
    private final String currency;

    public ActivityEventRecorder(ActivityEventRepository events, RetailTransactionRepository transactions,
                                 CurrentEmployee currentEmployee, ExposureClock clock,
                                 PlatformTransactionManager transactionManager,
                                 @Value("${possim.currency:CAD}") String currency) {
        this.events = events;
        this.transactions = transactions;
        this.currentEmployee = currentEmployee;
        this.clock = clock;
        this.failureTransaction = new TransactionTemplate(transactionManager);
        this.currency = currency;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void append(ActivityEventDraft draft) {
        if (draft.dedupKey() != null && events.existsByDedupKey(draft.dedupKey())) {
            return;
        }
        RetailTransaction returnTx = draft.returnTransaction();
        Employee opener = returnTx.getEmployee();
        BigDecimal amount = draft.amount() == null ? null : RefundCalculator.money(draft.amount());
        events.saveAndFlush(new ActivityEvent(
                UUID.randomUUID().toString(),
                draft.type(),
                clock.instant(),
                draft.actor(),
                draft.actor().getRole(),
                draft.actor().getUsername(),
                opener,
                opener == null ? null : opener.getRole(),
                opener == null ? null : opener.getUsername(),
                returnTx.getCustomer(),
                returnTx,
                returnTx.getOriginalTransaction(),
                amount,
                currency,
                draft.outcome(),
                draft.correlationId(),
                draft.dedupKey(),
                draft.evidence()));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<String> openAuthorizationCorrelation(Long returnId) {
        return events.findFirstByReturnTransactionIdAndTypeOrderByIdDesc(
                        returnId, ActivityEventType.AUTHORIZATION_ATTEMPTED)
                .map(ActivityEvent::getCorrelationId);
    }

    public void recordRouteFailure(Long returnId) {
        failureTransaction.executeWithoutResult(status -> writeFailure(returnId, ROUTE_FAILED, false));
    }

    public void recordOperationalFailure(Long returnId, String reason) {
        failureTransaction.executeWithoutResult(status -> writeFailure(returnId, reason, true));
    }

    private void writeFailure(Long returnId, String reason, boolean includeReasonInKey) {
        RetailTransaction returnTx = transactions.findById(returnId).orElse(null);
        if (returnTx == null) {
            return;
        }
        String correlation = openAuthorizationCorrelation(returnId).orElse(null);
        if (correlation == null) {
            return;
        }
        String dedup = includeReasonInKey
                ? "return:" + returnId + ":failed:" + correlation + ":" + reason
                : "return:" + returnId + ":failed:" + correlation;
        append(new ActivityEventDraft(
                ActivityEventType.AUTHORIZATION_FAILED,
                currentEmployee.require(),
                returnTx,
                RefundCalculator.total(returnTx.getLines()),
                ActivityOutcome.FAILED,
                correlation,
                dedup,
                ActivityEvidence.json(Map.of("reason", reason))));
    }
}
