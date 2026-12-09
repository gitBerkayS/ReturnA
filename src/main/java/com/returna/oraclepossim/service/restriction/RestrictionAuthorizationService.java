package com.returna.oraclepossim.service.restriction;

import com.returna.oraclepossim.dto.restriction.RestrictionDecisionRequest;
import com.returna.oraclepossim.dto.restriction.RestrictionStatusResponse;
import com.returna.oraclepossim.exception.RequestValidationException;
import com.returna.oraclepossim.exception.returns.ReturnCompletionException;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.restriction.OperationalRestriction;
import com.returna.oraclepossim.model.restriction.RestrictionScope;
import com.returna.oraclepossim.model.restriction.RestrictionState;
import com.returna.oraclepossim.repository.restriction.OperationalRestrictionRepository;
import com.returna.oraclepossim.service.exposure.ExposureClock;
import com.returna.oraclepossim.service.exposure.FinancialLockOrder;
import com.returna.oraclepossim.service.identity.CurrentEmployee;
import com.returna.oraclepossim.service.returns.RefundCalculator;
import jakarta.persistence.EntityManager;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Records an explicit manager decision for one restriction cycle.
 *
 * <p>The signed-in session is the existing authentication. This service reads that employee again
 * and checks the manager role. It does not accept an employee id from the client, and a session
 * by itself does not change the row. There is no second factor in the current authentication
 * architecture, so the explicit decision, justification, scope, and cycle are the authorization.
 */
@Service
public class RestrictionAuthorizationService {

    private final OperationalRestrictionRepository restrictions;
    private final RestrictionService restrictionService;
    private final FinancialLockOrder locks;
    private final CurrentEmployee currentEmployee;
    private final RestrictionPolicy policy;
    private final ExposureClock clock;
    private final EntityManager entityManager;

    public RestrictionAuthorizationService(OperationalRestrictionRepository restrictions,
                                           RestrictionService restrictionService, FinancialLockOrder locks,
                                           CurrentEmployee currentEmployee, RestrictionPolicy policy,
                                           ExposureClock clock, EntityManager entityManager) {
        this.restrictions = restrictions;
        this.restrictionService = restrictionService;
        this.locks = locks;
        this.currentEmployee = currentEmployee;
        this.policy = policy;
        this.clock = clock;
        this.entityManager = entityManager;
    }

    @Transactional
    public RestrictionStatusResponse decide(Long restrictionId, RestrictionDecisionRequest request) {
        Employee manager = requireManager();
        String decision = requireDecision(request);
        String justification = requireJustification(request == null ? null : request.justification());
        RestrictionScope scope = requireScope(request);
        long subjectId = requireSubject(request);
        int cycle = requireCycle(request);
        BigDecimal amount = "AUTHORIZE".equals(decision) ? requireAmount(request) : rejectAmount(request);

        OperationalRestriction row = restrictions.findById(restrictionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Restriction " + restrictionId + " was not found"));
        if (row.getScopeType() == RestrictionScope.CUSTOMER) {
            locks.lockSubjects(row.getSubjectId());
        } else {
            locks.lockSubjects(null, row.getSubjectId());
        }
        entityManager.refresh(row);
        if (row.getScopeType() != scope || row.getSubjectId() != subjectId) {
            throw new ReturnCompletionException("The restriction does not match the requested scope");
        }
        if (row.getCycle() != cycle) {
            throw new ReturnCompletionException("The restriction cycle is no longer current");
        }
        int observed = requireSequence(request);
        if (row.getScopeType() == RestrictionScope.EMPLOYEE && row.getSubjectId() == manager.getId()) {
            throw new ReturnCompletionException("A manager cannot authorize their own employee restriction");
        }
        Instant now = clock.instant();
        if (observed != row.getActionSequence()) {
            if (sameDecision(row, manager, decision, amount, justification, observed, now)) {
                return RestrictionViews.of(row, now);
            }
            throw new ReturnCompletionException("The restriction has changed since this decision was read");
        }
        if ("MAINTAIN".equals(decision)) {
            String previous = row.getState().name();
            row.maintain(justification);
            restrictions.saveAndFlush(row);
            restrictionService.recordMaintain(row, manager, previous);
            return RestrictionViews.of(row, now);
        }
        if (row.getState() == RestrictionState.AUTHORIZED && row.usable(now, null)) {
            throw new ReturnCompletionException("This restriction cycle already has an authorization");
        }
        row.grant(amount, now, now.plus(policy.getAuthorizationTtl()), manager, justification);
        restrictions.saveAndFlush(row);
        restrictionService.recordGrant(row, manager);
        return RestrictionViews.of(row, now);
    }

    private Employee requireManager() {
        Employee manager = currentEmployee.require();
        if (manager.getRole() != EmployeeRole.MANAGER) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "A manager must authorize a restriction");
        }
        return manager;
    }

    private static String requireDecision(RestrictionDecisionRequest request) {
        if (request == null || request.decision() == null || request.decision().isBlank()) {
            throw new RequestValidationException("Authorization decision is required");
        }
        String decision = request.decision().trim();
        if (!decision.equals("AUTHORIZE") && !decision.equals("MAINTAIN")) {
            throw new RequestValidationException("Authorization decision must be AUTHORIZE or MAINTAIN");
        }
        return decision;
    }

    private static String requireJustification(String value) {
        if (value == null || value.isBlank()) {
            throw new RequestValidationException("A justification is required");
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            throw new RequestValidationException("A justification is required");
        }
        if (trimmed.length() > 1000) {
            throw new RequestValidationException("Justification must be 1000 characters or fewer");
        }
        return trimmed;
    }

    private static RestrictionScope requireScope(RestrictionDecisionRequest request) {
        if (request.scope() == null || request.scope().isBlank()) {
            throw new RequestValidationException("Restriction scope, subject, and cycle are required");
        }
        try {
            return RestrictionScope.valueOf(request.scope().trim());
        } catch (IllegalArgumentException ex) {
            throw new RequestValidationException("Restriction scope must be CUSTOMER or EMPLOYEE");
        }
    }

    private static long requireSubject(RestrictionDecisionRequest request) {
        if (request.subjectId() == null || request.subjectId() <= 0) {
            throw new RequestValidationException("Restriction scope, subject, and cycle are required");
        }
        return request.subjectId();
    }

    private static int requireCycle(RestrictionDecisionRequest request) {
        if (request.cycle() == null || request.cycle() < 1) {
            throw new RequestValidationException("Restriction scope, subject, and cycle are required");
        }
        return request.cycle();
    }

    private static int requireSequence(RestrictionDecisionRequest request) {
        if (request.actionSequence() == null || request.actionSequence() < 0) {
            throw new RequestValidationException("The restriction action sequence is required");
        }
        return request.actionSequence();
    }

    private BigDecimal requireAmount(RestrictionDecisionRequest request) {
        if (request.authorizedAmount() == null) {
            throw new RequestValidationException("Authorized amount is required");
        }
        BigDecimal amount = RefundCalculator.money(request.authorizedAmount());
        if (amount.signum() <= 0) {
            throw new RequestValidationException("Authorized amount must be greater than zero");
        }
        if (amount.compareTo(policy.getAuthorizationMaxAmount()) > 0) {
            throw new RequestValidationException("Authorized amount exceeds the per-cycle limit");
        }
        return amount;
    }

    private static BigDecimal rejectAmount(RestrictionDecisionRequest request) {
        if (request.authorizedAmount() != null) {
            throw new RequestValidationException("MAINTAIN does not grant an amount");
        }
        return null;
    }

    /**
     * A retry of the decision that produced the current row. It matches only the immediately
     * previous sequence, and an authorization retry also has to still be live. An exhausted or
     * expired grant is not refreshed by the request that created it.
     */
    private static boolean sameDecision(OperationalRestriction row, Employee manager, String decision,
                                        BigDecimal amount, String justification, int observed, Instant now) {
        if (row.getActionSequence() != observed + 1 || !decision.equals(row.getAuthorizationDecision())) {
            return false;
        }
        if (row.getJustification() == null || !row.getJustification().equals(justification)) {
            return false;
        }
        if ("MAINTAIN".equals(decision)) {
            return row.getState() == RestrictionState.ACTIVE;
        }
        return row.getState() == RestrictionState.AUTHORIZED
                && row.usable(now, null)
                && row.getAuthorizedBy() != null
                && row.getAuthorizedBy().getId().equals(manager.getId())
                && amount != null
                && row.getAuthorizedAmount() != null
                && row.getAuthorizedAmount().compareTo(amount) == 0;
    }
}
