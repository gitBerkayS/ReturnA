package com.returna.oraclepossim.service.returns;

import com.returna.oraclepossim.authorization.AuthorizationResult;
import com.returna.oraclepossim.authorization.ReturnAuthorizationContext;
import com.returna.oraclepossim.authorization.TenderAuthorizationRouter;
import com.returna.oraclepossim.dto.exposure.EnforcementResponse;
import com.returna.oraclepossim.dto.returns.ReturnResponse;
import com.returna.oraclepossim.dto.returns.SelectTenderRequest;
import com.returna.oraclepossim.exception.RequestValidationException;
import com.returna.oraclepossim.exception.exposure.FinancialHoldException;
import com.returna.oraclepossim.exception.returns.ReturnCompletionException;
import com.returna.oraclepossim.exception.returns.ReturnNotEditableException;
import com.returna.oraclepossim.exception.returns.ReturnNotFoundException;
import com.returna.oraclepossim.model.activity.ActivityEventType;
import com.returna.oraclepossim.model.activity.ActivityOutcome;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.model.transaction.TenderLine;
import com.returna.oraclepossim.model.transaction.TenderType;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.model.transaction.TransactionType;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.repository.transaction.TenderLineRepository;
import com.returna.oraclepossim.service.activity.ActivityEventDraft;
import com.returna.oraclepossim.service.exposure.EnforcementMapper;
import com.returna.oraclepossim.service.exposure.ExposureProjection;
import com.returna.oraclepossim.service.exposure.ExposureService;
import com.returna.oraclepossim.service.exposure.FinancialLockOrder;
import com.returna.oraclepossim.service.activity.ActivityEventRecorder;
import com.returna.oraclepossim.service.activity.ActivityEvidence;
import com.returna.oraclepossim.service.identity.CurrentEmployee;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class TenderService {

    private final RetailTransactionRepository transactions;
    private final TenderLineRepository tenders;
    private final ReturnService returns;
    private final CurrentEmployee currentEmployee;
    private final ReturnMapper mapper;
    private final TenderAuthorizationRouter authorization;
    private final ActivityEventRecorder events;
    private final FinancialLockOrder locks;
    private final ExposureService exposure;
    private final EnforcementMapper enforcement;
    private final TransactionTemplate transactionsTemplate;

    public TenderService(RetailTransactionRepository transactions, TenderLineRepository tenders,
                         ReturnService returns, CurrentEmployee currentEmployee, ReturnMapper mapper,
                         TenderAuthorizationRouter authorization, ActivityEventRecorder events,
                         FinancialLockOrder locks, ExposureService exposure, EnforcementMapper enforcement,
                         PlatformTransactionManager transactionManager) {
        this.transactions = transactions;
        this.tenders = tenders;
        this.returns = returns;
        this.currentEmployee = currentEmployee;
        this.mapper = mapper;
        this.authorization = authorization;
        this.events = events;
        this.locks = locks;
        this.exposure = exposure;
        this.enforcement = enforcement;
        this.transactionsTemplate = new TransactionTemplate(transactionManager);
    }

    @Transactional
    public ReturnResponse selectTender(Long returnId, SelectTenderRequest request) {
        Employee actor = currentEmployee.require();
        if (request != null && request.amount() != null) {
            throw new RequestValidationException(
                    "Refund amounts are calculated from the original purchase price and cannot be submitted by the client");
        }
        if (request == null || request.tenderType() == null) {
            throw new RequestValidationException("Tender type is required");
        }
        RetailTransaction returnTx = locks.lockReturn(returnId);
        if (!ReturnStatePolicy.canSelectTender(returnTx.getStatus())) {
            throw new ReturnNotEditableException("Add items before selecting a refund tender");
        }
        if (returnTx.getLines().isEmpty()) {
            throw new ReturnCompletionException("Return has no items");
        }
        BigDecimal total = RefundCalculator.total(returnTx.getLines());
        if (total.signum() <= 0) {
            throw new RequestValidationException("Refund total must be greater than zero");
        }
        String previousType = returnTx.getTenderLines().isEmpty()
                ? null
                : returnTx.getTenderLines().get(0).getType().name();
        replaceTender(returnTx, request.tenderType(), total);
        if (previousType == null || !previousType.equals(request.tenderType().name())) {
            Map<String, Object> evidence = new LinkedHashMap<>();
            evidence.put("tenderType", request.tenderType().name());
            if (previousType != null) {
                evidence.put("previousTenderType", previousType);
            }
            events.append(new ActivityEventDraft(
                    ActivityEventType.RETURN_TENDER_SELECTED,
                    actor,
                    returnTx,
                    total,
                    ActivityOutcome.COMMITTED,
                    null,
                    null,
                    ActivityEvidence.json(evidence)));
        }
        return mapper.toResponse(transactions.save(returnTx));
    }

    public ReturnResponse complete(Long returnId) {
        currentEmployee.require();
        ReturnAuthorizationContext context = transactionsTemplate.execute(status -> prepare(returnId));
        if (context == null) {
            throw new ReturnCompletionException("Return could not be prepared for authorization");
        }
        AuthorizationResult result;
        try {
            result = authorization.authorize(context);
        } catch (RuntimeException ex) {
            recordRouteFailure(returnId, ex);
            throw ex;
        }
        ApplyResult applied;
        try {
            applied = transactionsTemplate.execute(status -> apply(returnId, context.version(), result));
        } catch (MissingAuthorizationDecisionException ex) {
            recordRouteFailure(returnId, ex);
            throw ex;
        }
        if (applied == null || applied.response() == null) {
            throw new ReturnCompletionException(applied == null
                    ? "Return could not be updated with the authorization decision"
                    : applied.message());
        }
        return applied.response();
    }

    private ReturnAuthorizationContext prepare(Long returnId) {
        RetailTransaction returnTx = locks.lockReturn(returnId);
        rejectTerminalStatus(returnTx);
        if (!ReturnStatePolicy.canAttemptAuthorization(returnTx.getStatus())) {
            throw new ReturnCompletionException("Return is not ready to complete");
        }
        if (returnTx.getLines().isEmpty()) {
            throw new ReturnCompletionException("Return has no items");
        }
        if (returnTx.getTenderLines().isEmpty()) {
            throw new ReturnCompletionException("Select a refund tender before completing the return");
        }
        returns.assertQuantitiesStillReturnable(returnTx);
        BigDecimal total = RefundCalculator.total(returnTx.getLines());
        if (total.signum() <= 0) {
            throw new RequestValidationException("Refund total must be greater than zero");
        }
        replaceTender(returnTx, returnTx.getTenderLines().get(0).getType(), total);
        // Claim capacity before the route runs. A retry of the same attempt reuses this row.
        exposure.reserve(returnTx, total);
        boolean startingAttempt = returnTx.getStatus() == TransactionStatus.READY_FOR_TENDER;
        if (startingAttempt) {
            returnTx.setStatus(TransactionStatus.PENDING_AUTHORIZATION);
        }
        transactions.saveAndFlush(returnTx);
        beginAuthorization(returnTx, total, startingAttempt);
        return mapper.toContext(returnTx, total);
    }

    private ApplyResult apply(Long returnId, Long expectedVersion, AuthorizationResult result) {
        RetailTransaction returnTx = locks.lockReturn(returnId);
        if (expectedVersion == null || !expectedVersion.equals(returnTx.getVersion())
                || returnTx.getStatus() != TransactionStatus.PENDING_AUTHORIZATION) {
            if (returnTx.getStatus() == TransactionStatus.PENDING_AUTHORIZATION) {
                recordAuthorizationRejection(returnTx, "STALE");
            }
            return ApplyResult.rejected("The return changed before the authorization decision could be applied");
        }
        if (result == null || result.decision() == null) {
            throw new MissingAuthorizationDecisionException();
        }
        try {
            returns.assertQuantitiesStillReturnable(returnTx);
        } catch (RequestValidationException ex) {
            exposure.release(returnTx);
            recordAuthorizationRejection(returnTx, "QUANTITY");
            returnTx.setStatus(TransactionStatus.READY_FOR_TENDER);
            transactions.save(returnTx);
            return ApplyResult.rejected(ex.getMessage());
        }
        BigDecimal total = RefundCalculator.total(returnTx.getLines());
        exposure.alignReservedAmount(returnTx, total);
        ActivityOutcome outcome;
        boolean stopLoss = false;
        switch (result.decision()) {
            case DENY -> {
                exposure.release(returnTx);
                returnTx.setStatus(TransactionStatus.DENIED);
                outcome = ActivityOutcome.DENIED;
            }
            case MANAGER_REVIEW -> {
                stopLoss = holdForStopLoss(returnTx);
                returnTx.setStatus(TransactionStatus.PENDING_MANAGER);
                outcome = ActivityOutcome.MANAGER_REVIEW;
            }
            case APPROVE -> {
                stopLoss = holdForStopLoss(returnTx);
                if (stopLoss) {
                    returnTx.setStatus(TransactionStatus.PENDING_MANAGER);
                    outcome = ActivityOutcome.MANAGER_REVIEW;
                } else {
                    exposure.settle(returnTx, total);
                    returnTx.getTenderLines().get(0).setAmount(total);
                    returnTx.setStatus(TransactionStatus.COMPLETED);
                    outcome = ActivityOutcome.APPROVED;
                }
            }
            default -> throw new ReturnCompletionException("Unsupported authorization decision");
        }
        transactions.saveAndFlush(returnTx);
        recordAuthorizationDecision(returnTx, total, outcome, result, stopLoss);
        return ApplyResult.ok(mapper.toResponse(returnTx));
    }

    /**
     * A route denial is not converted into a hold. Stop-loss only tightens an approval or a review.
     */
    private boolean holdForStopLoss(RetailTransaction returnTx) {
        ExposureProjection projection = exposure.project(returnTx);
        if (!projection.exceeds()) {
            return false;
        }
        exposure.recordStopLoss(returnTx, projection);
        return true;
    }

    private void rejectTerminalStatus(RetailTransaction returnTx) {
        if (returnTx.getStatus() == TransactionStatus.COMPLETED) {
            throw new ReturnCompletionException("Return is already completed");
        }
        if (returnTx.getStatus() == TransactionStatus.DENIED) {
            throw new ReturnCompletionException("A denied return cannot be completed");
        }
        if (returnTx.getStatus() == TransactionStatus.PENDING_MANAGER) {
            EnforcementResponse held = enforcement.find(returnTx.getId());
            if (held != null && ExposureService.STOP_LOSS.equals(held.code())) {
                throw new FinancialHoldException("Return is waiting for manager review", held);
            }
            throw new ReturnCompletionException("Return is waiting for manager review");
        }
        if (returnTx.getStatus() == TransactionStatus.CANCELLED) {
            throw new ReturnCompletionException("A cancelled return cannot be completed");
        }
    }

    private RetailTransaction lockReturn(Long returnId) {
        RetailTransaction returnTx = requireReturn(returnId);
        if (returnTx.getOriginalTransaction() == null) {
            throw new ReturnCompletionException("Return is not linked to an original sale");
        }
        Long originalId = returnTx.getOriginalTransaction().getId();
        transactions.lockById(originalId).orElseThrow(() -> new ReturnNotFoundException(returnId));
        returnTx = transactions.lockById(returnId).orElseThrow(() -> new ReturnNotFoundException(returnId));
        if (returnTx.getType() != TransactionType.RETURN) {
            throw new ReturnNotFoundException(returnId);
        }
        return returnTx;
    }

    private void beginAuthorization(RetailTransaction returnTx, BigDecimal total, boolean startingAttempt) {
        if (!startingAttempt && events.openAuthorizationCorrelation(returnTx.getId()).isPresent()) {
            return;
        }
        String correlation = UUID.randomUUID().toString();
        events.append(new ActivityEventDraft(
                ActivityEventType.AUTHORIZATION_ATTEMPTED,
                currentEmployee.require(),
                returnTx,
                total,
                ActivityOutcome.COMMITTED,
                correlation,
                "return:" + returnTx.getId() + ":attempt:" + correlation,
                authorizationEvidence(returnTx, null, false)));
    }

    private void recordAuthorizationDecision(RetailTransaction returnTx, BigDecimal total, ActivityOutcome outcome,
                                             AuthorizationResult result, boolean stopLoss) {
        String correlation = events.openAuthorizationCorrelation(returnTx.getId())
                .orElseGet(() -> UUID.randomUUID().toString());
        events.append(new ActivityEventDraft(
                ActivityEventType.AUTHORIZATION_DECIDED,
                currentEmployee.require(),
                returnTx,
                total,
                outcome,
                correlation,
                "return:" + returnTx.getId() + ":decided:" + correlation,
                authorizationEvidence(returnTx, result, stopLoss)));
    }

    private void recordAuthorizationRejection(RetailTransaction returnTx, String reason) {
        String correlation = events.openAuthorizationCorrelation(returnTx.getId()).orElse(null);
        if (correlation == null) {
            return;
        }
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("reason", reason);
        if (!returnTx.getTenderLines().isEmpty()) {
            evidence.put("tenderType", returnTx.getTenderLines().get(0).getType().name());
        }
        events.append(new ActivityEventDraft(
                ActivityEventType.AUTHORIZATION_REJECTED,
                currentEmployee.require(),
                returnTx,
                RefundCalculator.total(returnTx.getLines()),
                ActivityOutcome.REJECTED,
                correlation,
                "return:" + returnTx.getId() + ":rejected:" + correlation,
                ActivityEvidence.json(evidence)));
    }

    private String authorizationEvidence(RetailTransaction returnTx, AuthorizationResult result, boolean stopLoss) {
        Map<String, Object> evidence = new LinkedHashMap<>();
        if (result != null && result.decision() != null) {
            evidence.put("decision", result.decision().name());
        }
        if (stopLoss) {
            evidence.put("enforcement", ExposureService.STOP_LOSS);
        }
        if (!returnTx.getTenderLines().isEmpty()) {
            evidence.put("tenderType", returnTx.getTenderLines().get(0).getType().name());
        }
        evidence.put("route", authorization.selectedRoute());
        return ActivityEvidence.json(evidence);
    }

    private void recordRouteFailure(Long returnId, RuntimeException failure) {
        try {
            events.recordRouteFailure(returnId);
        } catch (RuntimeException recordingFailure) {
            failure.addSuppressed(recordingFailure);
        }
    }

    private record ApplyResult(ReturnResponse response, String message) {
        static ApplyResult ok(ReturnResponse response) {
            return new ApplyResult(response, null);
        }

        static ApplyResult rejected(String message) {
            return new ApplyResult(null, message);
        }
    }

    private void replaceTender(RetailTransaction returnTx, TenderType tenderType, BigDecimal total) {
        if (!returnTx.getTenderLines().isEmpty()) {
            TenderLine tender = returnTx.getTenderLines().get(0);
            tender.setType(tenderType);
            tender.setAmount(total);
            List<TenderLine> extras = new ArrayList<>(returnTx.getTenderLines()).subList(1, returnTx.getTenderLines().size());
            for (TenderLine extra : new ArrayList<>(extras)) {
                returnTx.getTenderLines().remove(extra);
                tenders.delete(extra);
            }
            return;
        }
        TenderLine tender = new TenderLine(tenderType, total);
        tender.setTransaction(returnTx);
        tenders.save(tender);
        returnTx.getTenderLines().add(tender);
    }

    private RetailTransaction requireReturn(Long returnId) {
        RetailTransaction returnTx = transactions.findById(returnId)
                .orElseThrow(() -> new ReturnNotFoundException(returnId));
        if (returnTx.getType() != TransactionType.RETURN) {
            throw new ReturnNotFoundException(returnId);
        }
        return returnTx;
    }

    private static final class MissingAuthorizationDecisionException extends ReturnCompletionException {

        private MissingAuthorizationDecisionException() {
            super("Tender authorization did not return a decision");
        }
    }
}
