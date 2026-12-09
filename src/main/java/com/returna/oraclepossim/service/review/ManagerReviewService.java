package com.returna.oraclepossim.service.review;

import com.returna.oraclepossim.dto.returns.ReturnResponse;
import com.returna.oraclepossim.dto.review.ManagerDecisionRequest;
import com.returna.oraclepossim.exception.RequestValidationException;
import com.returna.oraclepossim.exception.returns.ReturnCompletionException;
import com.returna.oraclepossim.model.activity.ActivityEventType;
import com.returna.oraclepossim.model.activity.ActivityOutcome;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.review.ManagerReview;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.repository.review.ManagerReviewRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.service.activity.ActivityEventDraft;
import com.returna.oraclepossim.service.activity.ActivityEventRecorder;
import com.returna.oraclepossim.service.activity.ActivityEvidence;
import com.returna.oraclepossim.service.exposure.ExposureClock;
import com.returna.oraclepossim.service.exposure.ExposureService;
import com.returna.oraclepossim.service.exposure.FinancialLockOrder;
import com.returna.oraclepossim.service.identity.CurrentEmployee;
import com.returna.oraclepossim.service.restriction.RestrictionGuard;
import com.returna.oraclepossim.service.restriction.RestrictionPolicy;
import com.returna.oraclepossim.service.restriction.RestrictionService;
import com.returna.oraclepossim.service.returns.RefundCalculator;
import com.returna.oraclepossim.service.returns.ReturnMapper;
import com.returna.oraclepossim.service.returns.ReturnService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class ManagerReviewService {

    private final RetailTransactionRepository transactions;
    private final ManagerReviewRepository reviews;
    private final ReturnService returns;
    private final CurrentEmployee currentEmployee;
    private final ReturnMapper mapper;
    private final ActivityEventRecorder events;
    private final FinancialLockOrder locks;
    private final ExposureService exposure;
    private final ExposureClock clock;
    private final RestrictionPolicy restrictionPolicy;
    private final RestrictionGuard restrictions;
    private final RestrictionService restrictionService;

    public ManagerReviewService(RetailTransactionRepository transactions, ManagerReviewRepository reviews,
                                ReturnService returns, CurrentEmployee currentEmployee, ReturnMapper mapper,
                                ActivityEventRecorder events, FinancialLockOrder locks, ExposureService exposure,
                                ExposureClock clock, RestrictionPolicy restrictionPolicy, RestrictionGuard restrictions,
                                RestrictionService restrictionService) {
        this.transactions = transactions;
        this.reviews = reviews;
        this.returns = returns;
        this.currentEmployee = currentEmployee;
        this.mapper = mapper;
        this.events = events;
        this.locks = locks;
        this.exposure = exposure;
        this.clock = clock;
        this.restrictionPolicy = restrictionPolicy;
        this.restrictions = restrictions;
        this.restrictionService = restrictionService;
    }

    @Transactional
    public ReturnResponse decide(Long returnId, ManagerDecisionRequest request) {
        Employee manager = currentEmployee.require();
        if (manager.getRole() != EmployeeRole.MANAGER) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "A manager must resolve a held return");
        }
        String decision = requireDecision(request);
        String note = note(request == null ? null : request.note());
        RetailTransaction returnTx = restrictionPolicy.enabled()
                ? locks.lockReturn(returnId, manager.getId())
                : locks.lockReturn(returnId);
        if (returnTx.getStatus() != TransactionStatus.PENDING_MANAGER) {
            throw new ReturnCompletionException("Return is not waiting for a manager");
        }
        if (reviews.findByReturnTransactionId(returnId).isPresent()) {
            throw new ReturnCompletionException("This return already has a manager decision");
        }
        if ("APPROVE".equals(decision)) {
            if (returnTx.getEmployee().getId().equals(manager.getId())) {
                throw new ReturnCompletionException("A manager cannot approve a return they opened");
            }
            restrictions.assertClear(returnTx, manager, RefundCalculator.total(returnTx.getLines()));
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
            // This approval settles one held return. It does not raise the automatic ceiling
            // and it does not authorize the customer or the employee for a later refund.
            if (restrictionPolicy.enabled()) {
                restrictionService.consume(returnTx, manager, total);
            }
            exposure.settle(returnTx, total);
            returnTx.getTenderLines().get(0).setAmount(total);
            returnTx.setStatus(TransactionStatus.COMPLETED);
        } else {
            exposure.release(returnTx);
            returnTx.setStatus(TransactionStatus.DENIED);
        }
        reviews.save(new ManagerReview(returnTx, manager, decision, note, clock.instant()));
        events.append(new ActivityEventDraft(
                ActivityEventType.MANAGER_DECIDED,
                manager,
                returnTx,
                RefundCalculator.total(returnTx.getLines()),
                "APPROVE".equals(decision) ? ActivityOutcome.APPROVED : ActivityOutcome.DENIED,
                null,
                "return:" + returnId + ":manager",
                ActivityEvidence.json(managerEvidence(returnTx, decision))));
        return mapper.toResponse(transactions.save(returnTx));
    }

    private static Map<String, Object> managerEvidence(RetailTransaction returnTx, String decision) {
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("decision", decision);
        evidence.put("returnBasis", returnTx.getReturnBasis().name());
        evidence.put("purchaseVerification", returnTx.getPurchaseVerification().name());
        return evidence;
    }

    private static String requireDecision(ManagerDecisionRequest request) {
        if (request == null || request.decision() == null || request.decision().isBlank()) {
            throw new RequestValidationException("Manager decision is required");
        }
        String decision = request.decision().trim();
        if (!decision.equals("APPROVE") && !decision.equals("DENY")) {
            throw new RequestValidationException("Manager decision must be APPROVE or DENY");
        }
        return decision;
    }

    /**
     * Same trim as a justification: {@link String#trim()} removes characters at or below U+0020.
     * A note that trims to empty is absent. A note is not required.
     */
    private static String note(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > 1000) {
            throw new RequestValidationException("Manager note must be 1000 characters or fewer");
        }
        return trimmed;
    }
}
