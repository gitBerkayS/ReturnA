package com.returna.oraclepossim.service.returns;

import com.returna.oraclepossim.authorization.AssessmentPayload;
import com.returna.oraclepossim.authorization.AuthorizationDecision;
import com.returna.oraclepossim.authorization.AuthorizationResult;
import com.returna.oraclepossim.authorization.ReturnAuthorizationContext;
import com.returna.oraclepossim.authorization.TenderAuthorizationRouter;
import com.returna.oraclepossim.dto.exposure.EnforcementResponse;
import com.returna.oraclepossim.dto.returns.ReturnResponse;
import com.returna.oraclepossim.dto.returns.SelectTenderRequest;
import com.returna.oraclepossim.exception.RequestValidationException;
import com.returna.oraclepossim.exception.returns.AuthorizationRouteException;
import com.returna.oraclepossim.exception.decision.OperationalDecisionException;
import com.returna.oraclepossim.exception.exposure.FinancialHoldException;
import com.returna.oraclepossim.exception.returns.ReturnCompletionException;
import com.returna.oraclepossim.exception.returns.ReturnNotEditableException;
import com.returna.oraclepossim.model.activity.ActivityEventType;
import com.returna.oraclepossim.model.activity.ActivityOutcome;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.model.transaction.TenderLine;
import com.returna.oraclepossim.model.transaction.TenderType;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.service.activity.ActivityEventDraft;
import com.returna.oraclepossim.service.activity.ActivityEventRecorder;
import com.returna.oraclepossim.service.activity.ActivityEvidence;
import com.returna.oraclepossim.service.behaviour.BehaviourPolicy;
import com.returna.oraclepossim.service.behaviour.BehaviourShadowService;
import com.returna.oraclepossim.service.decision.BehaviourEnforcementMode;
import com.returna.oraclepossim.service.decision.RefundDecisionEngine;
import com.returna.oraclepossim.service.decision.RefundDecisionService;
import com.returna.oraclepossim.service.exposure.EnforcementMapper;
import com.returna.oraclepossim.service.exposure.ExposureService;
import com.returna.oraclepossim.service.exposure.FinancialLockOrder;
import com.returna.oraclepossim.service.identity.CurrentEmployee;
import com.returna.oraclepossim.service.restriction.RestrictionGuard;
import com.returna.oraclepossim.service.restriction.RestrictionPolicy;
import com.returna.oraclepossim.service.restriction.RestrictionService;
import com.returna.oraclepossim.service.risk.RiskAssessmentStore;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class TenderService {

    private final RetailTransactionRepository transactions;
    private final ReturnService returns;
    private final CurrentEmployee currentEmployee;
    private final ReturnMapper mapper;
    private final TenderAuthorizationRouter authorization;
    private final RiskAssessmentStore assessments;
    private final ActivityEventRecorder events;
    private final FinancialLockOrder locks;
    private final ExposureService exposure;
    private final EnforcementMapper enforcement;
    private final BehaviourShadowService behaviour;
    private final BehaviourPolicy behaviourPolicy;
    private final RefundDecisionService decisions;
    private final RestrictionPolicy restrictionPolicy;
    private final RestrictionGuard restrictions;
    private final RestrictionService restrictionService;
    private final TransactionTemplate transactionsTemplate;

    public TenderService(RetailTransactionRepository transactions, ReturnService returns, CurrentEmployee currentEmployee,
                         ReturnMapper mapper, TenderAuthorizationRouter authorization, RiskAssessmentStore assessments,
                         ActivityEventRecorder events, FinancialLockOrder locks, ExposureService exposure,
                         EnforcementMapper enforcement, BehaviourShadowService behaviour,
                         BehaviourPolicy behaviourPolicy, RefundDecisionService decisions,
                         RestrictionPolicy restrictionPolicy, RestrictionGuard restrictions,
                         RestrictionService restrictionService, PlatformTransactionManager transactionManager) {
        this.transactions = transactions;
        this.returns = returns;
        this.currentEmployee = currentEmployee;
        this.mapper = mapper;
        this.authorization = authorization;
        this.assessments = assessments;
        this.events = events;
        this.locks = locks;
        this.exposure = exposure;
        this.enforcement = enforcement;
        this.behaviour = behaviour;
        this.behaviourPolicy = behaviourPolicy;
        this.decisions = decisions;
        this.restrictionPolicy = restrictionPolicy;
        this.restrictions = restrictions;
        this.restrictionService = restrictionService;
        this.transactionsTemplate = new TransactionTemplate(transactionManager);
    }

    @Transactional
    public ReturnResponse selectTender(Long returnId, SelectTenderRequest request) {
        Employee actor = currentEmployee.require();
        if (request != null && request.amount() != null) {
            throw new RequestValidationException(
                    "Refund amounts are calculated by the server and cannot be submitted by the client");
        }
        if (request == null || request.tenderType() == null) {
            throw new RequestValidationException("Tender type is required");
        }
        RetailTransaction returnTx = lock(returnId, actor);
        if (!ReturnStatePolicy.canSelectTender(returnTx.getStatus())) {
            throw new ReturnNotEditableException("Add items before selecting a refund tender");
        }
        restrictions.assertClear(returnTx, actor);
        if (returnTx.isBlind() && request.tenderType() != TenderType.STORE_CREDIT) {
            throw new RequestValidationException("A blind return can only be refunded as store credit");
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
            evidence.put("returnBasis", returnTx.getReturnBasis().name());
            evidence.put("purchaseVerification", returnTx.getPurchaseVerification().name());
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
            throw new AuthorizationRouteException();
        }
        ApplyResult applied;
        try {
            applied = transactionsTemplate.execute(status -> apply(returnId, context.version(), result));
        } catch (MissingAuthorizationDecisionException ex) {
            recordRouteFailure(returnId, ex);
            throw ex;
        } catch (OperationalDecisionException ex) {
            recordOperationalFailure(returnId, ex);
            throw ex;
        }
        if (applied == null || applied.response() == null) {
            throw new ReturnCompletionException(applied == null
                    ? "Return could not be updated with the authorization decision"
                    : applied.message());
        }
        if (behaviourPolicy.enforcementMode() == BehaviourEnforcementMode.SHADOW) {
            behaviour.record(returnId);
        }
        return applied.response();
    }

    private ReturnAuthorizationContext prepare(Long returnId) {
        Employee actor = currentEmployee.require();
        RetailTransaction returnTx = lock(returnId, actor);
        rejectTerminalStatus(returnTx, actor);
        if (!ReturnStatePolicy.canAttemptAuthorization(returnTx.getStatus())) {
            throw new ReturnCompletionException("Return is not ready to complete");
        }
        if (returnTx.getLines().isEmpty()) {
            throw new ReturnCompletionException("Return has no items");
        }
        returns.assertQuantitiesStillReturnable(returnTx);
        BigDecimal total = RefundCalculator.total(returnTx.getLines());
        if (total.signum() <= 0) {
            throw new RequestValidationException("Refund total must be greater than zero");
        }
        if (returnTx.getStatus() == TransactionStatus.READY_FOR_TENDER) {
            restrictions.assertClear(returnTx, actor, total);
        }
        if (returnTx.getTenderLines().isEmpty()) {
            throw new ReturnCompletionException("Select a refund tender before completing the return");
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
        RetailTransaction returnTx = lock(returnId, currentEmployee.require());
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
        RefundDecisionService.Assessment assessment = decisions.assess(returnTx, result, authorization.selectedRoute());
        RefundDecisionEngine.Verdict verdict = assessment.verdict();
        ActivityOutcome outcome = switch (verdict.outcome()) {
            case DENY -> {
                exposure.release(returnTx);
                returnTx.setStatus(TransactionStatus.DENIED);
                yield ActivityOutcome.DENIED;
            }
            case MANAGER_REVIEW -> {
                if (assessment.projection().exceeds()) {
                    exposure.recordStopLoss(returnTx, assessment.projection());
                }
                returnTx.setStatus(TransactionStatus.PENDING_MANAGER);
                yield ActivityOutcome.MANAGER_REVIEW;
            }
            case APPROVE -> {
                if (restrictionPolicy.enabled()) {
                    restrictionService.consume(returnTx, currentEmployee.require(), total);
                }
                exposure.settle(returnTx, total);
                returnTx.getTenderLines().get(0).setAmount(total);
                returnTx.setStatus(TransactionStatus.COMPLETED);
                yield ActivityOutcome.APPROVED;
            }
        };
        boolean stopLoss = assessment.projection().exceeds()
                && verdict.outcome() != AuthorizationDecision.DENY;
        transactions.saveAndFlush(returnTx);
        assessments.save(returnTx, result);
        recordAuthorizationDecision(returnTx, total, outcome, result, stopLoss, verdict);
        return ApplyResult.ok(mapper.toResponse(returnTx));
    }

    private RetailTransaction lock(Long returnId, Employee actor) {
        if (restrictionPolicy.enabled()) {
            return locks.lockReturn(returnId, actor.getId());
        }
        return locks.lockReturn(returnId);
    }

    private void rejectTerminalStatus(RetailTransaction returnTx, Employee actor) {
        if (returnTx.getStatus() == TransactionStatus.COMPLETED) {
            throw new ReturnCompletionException("Return is already completed");
        }
        if (returnTx.getStatus() == TransactionStatus.DENIED) {
            throw new ReturnCompletionException("A denied return cannot be completed");
        }
        if (returnTx.getStatus() == TransactionStatus.PENDING_MANAGER) {
            restrictions.assertClear(returnTx, actor, RefundCalculator.total(returnTx.getLines()));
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
                authorizationEvidence(returnTx, null, false, null)));
    }

    private void recordAuthorizationDecision(RetailTransaction returnTx, BigDecimal total, ActivityOutcome outcome,
                                             AuthorizationResult result, boolean stopLoss,
                                             RefundDecisionEngine.Verdict verdict) {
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
                authorizationEvidence(returnTx, result, stopLoss, verdict)));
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

    private String authorizationEvidence(RetailTransaction returnTx, AuthorizationResult result, boolean stopLoss,
                                         RefundDecisionEngine.Verdict verdict) {
        Map<String, Object> evidence = new LinkedHashMap<>();
        if (result != null && result.decision() != null) {
            evidence.put("decision", result.decision().name());
        }
        if (verdict != null) {
            evidence.put("outcome", verdict.outcome().name());
            evidence.put("governingReason", verdict.governingReason());
            evidence.put("behaviourMode", behaviourPolicy.enforcementMode().name());
            if (!verdict.reasonCodes().isEmpty()) {
                evidence.put("decisionReasons", verdict.reasonCodes());
            }
        }
        if (stopLoss) {
            evidence.put("enforcement", ExposureService.STOP_LOSS);
        }
        if (!returnTx.getTenderLines().isEmpty()) {
            evidence.put("tenderType", returnTx.getTenderLines().get(0).getType().name());
        }
        evidence.put("returnBasis", returnTx.getReturnBasis().name());
        evidence.put("purchaseVerification", returnTx.getPurchaseVerification().name());
        evidence.put("route", authorization.selectedRoute());
        if (result != null && result.assessment() != null) {
            AssessmentPayload assessment = result.assessment();
            evidence.put("policyVersion", assessment.policyVersion() == null ? "unscored" : assessment.policyVersion());
            if (assessment.reasons() != null) {
                List<String> codes = assessment.reasons().stream()
                        .filter(reason -> reason != null && reason.code() != null && !reason.code().isBlank())
                        .map(reason -> reason.code().trim())
                        .toList();
                if (!codes.isEmpty()) {
                    evidence.put("reasonCodes", codes);
                }
            }
        }
        return ActivityEvidence.json(evidence);
    }

    private void recordRouteFailure(Long returnId, RuntimeException failure) {
        try {
            events.recordRouteFailure(returnId);
        } catch (RuntimeException recordingFailure) {
            failure.addSuppressed(recordingFailure);
        }
    }

    private void recordOperationalFailure(Long returnId, OperationalDecisionException failure) {
        try {
            events.recordOperationalFailure(returnId, failure.reason());
        } catch (RuntimeException recordingFailure) {
            failure.addSuppressed(recordingFailure);
        }
    }

    private void replaceTender(RetailTransaction returnTx, TenderType tenderType, BigDecimal total) {
        if (!returnTx.getTenderLines().isEmpty()) {
            TenderLine tender = returnTx.getTenderLines().get(0);
            tender.setType(tenderType);
            tender.setAmount(total);
            while (returnTx.getTenderLines().size() > 1) {
                returnTx.getTenderLines().remove(returnTx.getTenderLines().size() - 1);
            }
            return;
        }
        returnTx.addTenderLine(new TenderLine(tenderType, total));
    }

    private record ApplyResult(ReturnResponse response, String message) {
        static ApplyResult ok(ReturnResponse response) {
            return new ApplyResult(response, null);
        }

        static ApplyResult rejected(String message) {
            return new ApplyResult(null, message);
        }
    }

    private static final class MissingAuthorizationDecisionException extends ReturnCompletionException {

        private MissingAuthorizationDecisionException() {
            super("Tender authorization did not return a decision");
        }
    }
}
