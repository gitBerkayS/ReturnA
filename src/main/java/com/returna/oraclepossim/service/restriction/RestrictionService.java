package com.returna.oraclepossim.service.restriction;

import com.returna.oraclepossim.dto.restriction.RestrictionStatusResponse;
import com.returna.oraclepossim.exception.RequestValidationException;
import com.returna.oraclepossim.exception.returns.ReturnCompletionException;
import com.returna.oraclepossim.model.activity.ActivityEventType;
import com.returna.oraclepossim.model.activity.ActivityOutcome;
import com.returna.oraclepossim.model.decision.RefundDecision;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.identity.EmployeeRole;
import com.returna.oraclepossim.model.restriction.OperationalRestriction;
import com.returna.oraclepossim.model.restriction.RestrictionEvent;
import com.returna.oraclepossim.model.restriction.RestrictionEventType;
import com.returna.oraclepossim.model.restriction.RestrictionScope;
import com.returna.oraclepossim.model.restriction.RestrictionState;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.repository.restriction.OperationalRestrictionRepository;
import com.returna.oraclepossim.repository.restriction.RestrictionEventRepository;
import com.returna.oraclepossim.service.activity.ActivityEventDraft;
import com.returna.oraclepossim.service.activity.ActivityEventRecorder;
import com.returna.oraclepossim.service.activity.ActivityEvidence;
import com.returna.oraclepossim.service.exposure.ExposureClock;
import com.returna.oraclepossim.service.identity.CurrentEmployee;
import com.returna.oraclepossim.service.restriction.RestrictionDisposition.ScopeCheck;
import com.returna.oraclepossim.service.restriction.RestrictionPolicyEngine.Trigger;
import com.returna.oraclepossim.service.returns.RefundCalculator;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * Writes a restriction inside the caller's transaction. The caller already holds the subject
 * locks. One row per scope is reused. A later qualification does not open a second row and does
 * not rewrite the first cycle's evidence columns.
 */
@Service
public class RestrictionService {

    private final OperationalRestrictionRepository restrictions;
    private final RestrictionEventRepository events;
    private final ActivityEventRecorder activity;
    private final RestrictionPolicy policy;
    private final ExposureClock clock;
    private final CurrentEmployee currentEmployee;

    public RestrictionService(OperationalRestrictionRepository restrictions, RestrictionEventRepository events,
                              ActivityEventRecorder activity, RestrictionPolicy policy, ExposureClock clock,
                              CurrentEmployee currentEmployee) {
        this.restrictions = restrictions;
        this.events = events;
        this.activity = activity;
        this.policy = policy;
        this.clock = clock;
        this.currentEmployee = currentEmployee;
    }

    public RestrictionPlan plan(Long customerId, Long openerId, Long actorId, List<Trigger> triggers,
                                BigDecimal amount) {
        return plan(customerId == null ? List.of() : List.of(customerId), openerId, actorId, triggers, amount);
    }

    /**
     * Same customer set as {@link RestrictionGuard}: purchaser, returning customer, and the sale's
     * customer. One id is one scope, so a person who is both purchaser and returning customer is
     * not planned twice.
     */
    public RestrictionPlan plan(RetailTransaction returnTx, Long actorId, List<Trigger> triggers, BigDecimal amount) {
        Long openerId = returnTx.getEmployee() == null ? null : returnTx.getEmployee().getId();
        return plan(RestrictionGuard.customerIds(returnTx, null), openerId, actorId, triggers, amount);
    }

    public RestrictionPlan plan(Collection<Long> customerIds, Long openerId, Long actorId, List<Trigger> triggers,
                                BigDecimal amount) {
        if (!policy.enabled()) {
            return new RestrictionPlan(false, false, true, true, false, List.of(), List.of());
        }
        List<Trigger> safeTriggers = triggers == null ? List.of() : triggers;
        List<ScopeCheck> scopes = new ArrayList<>();
        for (Subject subject : subjects(customerIds, openerId, actorId)) {
            scopes.add(new ScopeCheck(subject.scope(), subject.id(), find(subject.scope(), subject.id())));
        }
        for (Trigger trigger : safeTriggers) {
            boolean present = scopes.stream().anyMatch(scope ->
                    scope.scope() == trigger.scope() && scope.subjectId() == trigger.subjectId());
            if (!present) {
                scopes.add(new ScopeCheck(trigger.scope(), trigger.subjectId(),
                        find(trigger.scope(), trigger.subjectId())));
            }
        }
        BigDecimal money = amount == null ? null : RefundCalculator.money(amount);
        return RestrictionDisposition.evaluate(scopes, safeTriggers, money, clock.instant());
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void activate(RetailTransaction returnTx, RefundDecision decision, Employee actor, List<Trigger> triggers) {
        if (!policy.enabled() || triggers == null || triggers.isEmpty() || returnTx.getEmployee() == null) {
            return;
        }
        Long customerId = returnTx.getCustomer() == null ? null : returnTx.getCustomer().getId();
        Long actorId = actor == null ? null : actor.getId();
        persist(returnTx, decision, actor, plan(customerId, returnTx.getEmployee().getId(), actorId, triggers, null));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void persist(RetailTransaction returnTx, RefundDecision decision, Employee actor, RestrictionPlan plan) {
        if (!policy.enabled() || plan == null || actor == null) {
            return;
        }
        for (Trigger trigger : plan.creates()) {
            insert(returnTx, decision, actor, trigger);
        }
        for (Trigger trigger : plan.reactivations()) {
            reactivate(returnTx, decision, actor, trigger);
        }
    }

    /**
     * Reduces every live grant that this settlement is operating under. Call it in the settlement
     * transaction, after the subject locks, and only when the refund is actually settling.
     * Each distinct customer and employee is consumed once, including a returning customer whose
     * grant was required to permit the refund.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void consume(RetailTransaction returnTx, Employee actor, BigDecimal amount) {
        if (!policy.enabled() || returnTx.getEmployee() == null) {
            return;
        }
        BigDecimal money = RefundCalculator.money(amount);
        Instant now = clock.instant();
        for (Subject subject : subjects(RestrictionGuard.customerIds(returnTx, null),
                returnTx.getEmployee().getId(), actor.getId())) {
            OperationalRestriction row = find(subject.scope(), subject.id());
            if (row == null || row.getState() != RestrictionState.AUTHORIZED) {
                continue;
            }
            if (!row.usable(now, money)) {
                throw new ReturnCompletionException("Authorization capacity is no longer available");
            }
            int cycle = row.getCycle();
            row.consume(money);
            restrictions.saveAndFlush(row);
            String evidence = grantEvidence(row, "CONSUME", null);
            events.saveAndFlush(new RestrictionEvent(
                    row, RestrictionEventType.CONSUMED, row.currentReason(), returnTx, null, actor,
                    evidence, now));
            activity.append(new ActivityEventDraft(
                    ActivityEventType.RESTRICTION_CONSUMED,
                    actor,
                    returnTx,
                    money,
                    ActivityOutcome.COMMITTED,
                    null,
                    dedup(row, "seq:" + row.getActionSequence() + ":return:" + returnTx.getId()),
                    activityGrant(row, cycle)));
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordGrant(OperationalRestriction row, Employee manager) {
        String evidence = grantEvidence(row, "AUTHORIZE", row.getJustification());
        requireEvidenceFits(evidence);
        events.saveAndFlush(new RestrictionEvent(
                row, RestrictionEventType.AUTHORIZED, row.currentReason(), row.getReturnTransaction(), null,
                manager, evidence, clock.instant()));
        activity.append(new ActivityEventDraft(
                ActivityEventType.RESTRICTION_AUTHORIZED,
                manager,
                row.getReturnTransaction(),
                row.getAuthorizedAmount(),
                ActivityOutcome.COMMITTED,
                null,
                dedup(row, "grant:" + row.getActionSequence()),
                activityGrant(row, row.getCycle())));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordMaintain(OperationalRestriction row, Employee manager, String previousState) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("restrictionId", row.getId());
        fields.put("cycle", row.getCycle());
        fields.put("scope", row.getScopeType().name());
        fields.put("subjectId", row.getSubjectId());
        fields.put("previousState", previousState);
        fields.put("state", row.getState().name());
        fields.put("decision", "MAINTAIN");
        fields.put("reason", row.currentReason());
        fields.put("justification", row.getJustification());
        fields.put("restrictionPolicyVersion", policy.getPolicyVersion());
        fields.put("managerRole", manager.getRole().name());
        String evidence = ActivityEvidence.json(fields);
        requireEvidenceFits(evidence);
        events.saveAndFlush(new RestrictionEvent(
                row, RestrictionEventType.MAINTAINED, row.currentReason(), row.getReturnTransaction(), null,
                manager, evidence, clock.instant()));
        activity.append(new ActivityEventDraft(
                ActivityEventType.RESTRICTION_MAINTAINED,
                manager,
                row.getReturnTransaction(),
                null,
                ActivityOutcome.COMMITTED,
                null,
                dedup(row, "maintain:" + row.getActionSequence()),
                activityGrant(row, row.getCycle())));
    }

    @Transactional(readOnly = true)
    public RestrictionStatusResponse status(String scope, Long subjectId) {
        requireManager();
        RestrictionScope parsed = parseScope(scope, subjectId);
        OperationalRestriction row = restrictions.findByScopeTypeAndSubjectId(parsed, subjectId).orElse(null);
        if (row == null) {
            return RestrictionViews.clear(parsed.name(), subjectId);
        }
        return RestrictionViews.of(row, clock.instant());
    }

    @Transactional(readOnly = true)
    public RestrictionStatusResponse status(Long restrictionId) {
        requireManager();
        if (restrictionId == null) {
            throw new RequestValidationException("Restriction id is required");
        }
        OperationalRestriction row = restrictions.findById(restrictionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Restriction " + restrictionId + " was not found"));
        return RestrictionViews.of(row, clock.instant());
    }

    private void insert(RetailTransaction returnTx, RefundDecision decision, Employee actor, Trigger trigger) {
        if (find(trigger.scope(), trigger.subjectId()) != null) {
            return;
        }
        OperationalRestriction row = restrictions.saveAndFlush(new OperationalRestriction(
                trigger.scope(),
                trigger.subjectId(),
                trigger.reason(),
                returnTx,
                decision,
                trigger.behaviourScore(),
                trigger.behaviourBand(),
                trigger.exposureAmount(),
                trigger.exposureLimit(),
                trigger.exposureExceeded(),
                trigger.currency(),
                trigger.behaviourPolicyVersion(),
                trigger.exposurePolicyVersion(),
                policy.getPolicyVersion(),
                trigger.managerAt(),
                trigger.highPriorityAt(),
                clock.instant()));
        String evidence = cycleEvidence(trigger, row, null, null);
        events.saveAndFlush(new RestrictionEvent(
                row, RestrictionEventType.CREATED, trigger.reason(), returnTx, decision, actor,
                evidence, row.getCreatedAt()));
        activity.append(new ActivityEventDraft(
                ActivityEventType.RESTRICTION_ACTIVATED,
                actor,
                returnTx,
                RefundCalculator.total(returnTx.getLines()),
                ActivityOutcome.COMMITTED,
                null,
                dedup(row, null),
                evidence));
    }

    private void reactivate(RetailTransaction returnTx, RefundDecision decision, Employee actor, Trigger trigger) {
        OperationalRestriction row = find(trigger.scope(), trigger.subjectId());
        if (row == null || row.getState() != RestrictionState.AUTHORIZED) {
            return;
        }
        if (AuthorizationCoverage.covers(row.currentReason(), trigger.reason())) {
            return;
        }
        int previousCycle = row.getCycle();
        String previousReason = row.currentReason();
        row.reactivate(trigger.reason());
        restrictions.saveAndFlush(row);
        String evidence = cycleEvidence(trigger, row, previousCycle, previousReason);
        events.saveAndFlush(new RestrictionEvent(
                row, RestrictionEventType.REACTIVATED, trigger.reason(), returnTx, decision, actor,
                evidence, clock.instant()));
        activity.append(new ActivityEventDraft(
                ActivityEventType.RESTRICTION_ACTIVATED,
                actor,
                returnTx,
                RefundCalculator.total(returnTx.getLines()),
                ActivityOutcome.COMMITTED,
                null,
                dedup(row, null),
                evidence));
    }

    private OperationalRestriction find(RestrictionScope scope, long subjectId) {
        return restrictions.findByScopeTypeAndSubjectId(scope, subjectId).orElse(null);
    }

    private static List<Subject> subjects(Collection<Long> customerIds, Long openerId, Long actorId) {
        List<Subject> subjects = new ArrayList<>();
        TreeSet<Long> orderedCustomers = new TreeSet<>();
        if (customerIds != null) {
            for (Long customerId : customerIds) {
                if (customerId != null) {
                    orderedCustomers.add(customerId);
                }
            }
        }
        for (Long customerId : orderedCustomers) {
            subjects.add(new Subject(RestrictionScope.CUSTOMER, customerId));
        }
        TreeSet<Long> employeeIds = new TreeSet<>();
        if (openerId != null) {
            employeeIds.add(openerId);
        }
        if (actorId != null) {
            employeeIds.add(actorId);
        }
        for (Long employeeId : employeeIds) {
            subjects.add(new Subject(RestrictionScope.EMPLOYEE, employeeId));
        }
        return subjects;
    }

    private void requireManager() {
        Employee caller = currentEmployee.require();
        if (caller.getRole() != EmployeeRole.MANAGER) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "A manager must read restriction status");
        }
    }

    private static RestrictionScope parseScope(String scope, Long subjectId) {
        if (scope == null || scope.isBlank() || subjectId == null) {
            throw new RequestValidationException("Restriction scope and subject id are required");
        }
        if (subjectId <= 0) {
            throw new RequestValidationException("Restriction subject id must be positive");
        }
        try {
            return RestrictionScope.valueOf(scope.trim());
        } catch (IllegalArgumentException ex) {
            throw new RequestValidationException("Restriction scope must be CUSTOMER or EMPLOYEE");
        }
    }

    private String cycleEvidence(Trigger trigger, OperationalRestriction row, Integer previousCycle,
                                 String previousReason) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("restrictionId", row.getId());
        fields.put("cycle", row.getCycle());
        if (previousCycle != null) {
            fields.put("previousCycle", previousCycle);
            fields.put("previousReason", previousReason);
            fields.put("previousState", RestrictionState.AUTHORIZED.name());
        }
        fields.put("scope", trigger.scope().name());
        fields.put("subjectId", trigger.subjectId());
        fields.put("reason", trigger.reason());
        fields.put("state", row.getState().name());
        if (trigger.behaviourScore() != null) {
            fields.put("behaviourScore", trigger.behaviourScore());
        }
        if (trigger.behaviourBand() != null) {
            fields.put("behaviourBand", trigger.behaviourBand());
        }
        if (trigger.exposureAmount() != null) {
            fields.put("exposure", trigger.exposureAmount().toPlainString());
        }
        if (trigger.exposureLimit() != null) {
            fields.put("limit", trigger.exposureLimit().toPlainString());
        }
        fields.put("exposureExceeded", trigger.exposureExceeded());
        if (trigger.currency() != null) {
            fields.put("currency", trigger.currency());
        }
        if (trigger.behaviourPolicyVersion() != null) {
            fields.put("behaviourPolicyVersion", trigger.behaviourPolicyVersion());
        }
        if (trigger.exposurePolicyVersion() != null) {
            fields.put("exposurePolicyVersion", trigger.exposurePolicyVersion());
        }
        fields.put("restrictionPolicyVersion", policy.getPolicyVersion());
        fields.put("managerAt", trigger.managerAt());
        fields.put("highPriorityAt", trigger.highPriorityAt());
        return ActivityEvidence.json(fields);
    }

    private String grantEvidence(OperationalRestriction row, String action, String justification) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("restrictionId", row.getId());
        fields.put("cycle", row.getCycle());
        fields.put("scope", row.getScopeType().name());
        fields.put("subjectId", row.getSubjectId());
        fields.put("action", action);
        fields.put("state", row.getState().name());
        fields.put("reason", row.currentReason());
        if (row.getAuthorizedAmount() != null) {
            fields.put("authorizedAmount", row.getAuthorizedAmount().toPlainString());
        }
        if (row.getRemainingAmount() != null) {
            fields.put("remainingAmount", row.getRemainingAmount().toPlainString());
        }
        if (row.getExpiresAt() != null) {
            fields.put("expiresAt", row.getExpiresAt().toString());
        }
        fields.put("restrictionPolicyVersion", policy.getPolicyVersion());
        fields.put("authorizationTtl", policy.getAuthorizationTtl().toString());
        if (justification != null) {
            fields.put("justification", justification);
        }
        return ActivityEvidence.json(fields);
    }

    private static String activityGrant(OperationalRestriction row, int cycle) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("restrictionId", row.getId());
        fields.put("cycle", cycle);
        fields.put("scope", row.getScopeType().name());
        fields.put("subjectId", row.getSubjectId());
        fields.put("state", row.getState().name());
        if (row.getRemainingAmount() != null) {
            fields.put("remainingAmount", row.getRemainingAmount().toPlainString());
        }
        return ActivityEvidence.json(fields);
    }

    private static void requireEvidenceFits(String evidence) {
        if (evidence != null && evidence.length() > 4000) {
            throw new RequestValidationException("Justification is too long to record");
        }
    }

    static String dedup(OperationalRestriction row, String suffix) {
        String key = "restriction:" + row.getScopeType().name() + ":" + row.getSubjectId() + ":cycle:" + row.getCycle();
        return suffix == null ? key : key + ":" + suffix;
    }

    private record Subject(RestrictionScope scope, long id) {
    }
}
