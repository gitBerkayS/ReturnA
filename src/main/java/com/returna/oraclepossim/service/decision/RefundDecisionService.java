package com.returna.oraclepossim.service.decision;

import com.returna.oraclepossim.authorization.AuthorizationDecision;
import com.returna.oraclepossim.authorization.AuthorizationResult;
import com.returna.oraclepossim.exception.decision.OperationalDecisionException;
import com.returna.oraclepossim.exception.returns.ReturnCompletionException;
import com.returna.oraclepossim.model.behaviour.BehaviourEvaluation;
import com.returna.oraclepossim.model.decision.RefundDecision;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.repository.behaviour.BehaviourEvaluationRepository;
import com.returna.oraclepossim.repository.decision.RefundDecisionRepository;
import com.returna.oraclepossim.service.behaviour.BehaviourFactsAssembler;
import com.returna.oraclepossim.service.behaviour.BehaviourMath;
import com.returna.oraclepossim.service.behaviour.BehaviourIds;
import com.returna.oraclepossim.service.behaviour.BehaviourPolicy;
import com.returna.oraclepossim.service.behaviour.BehaviourResult;
import com.returna.oraclepossim.service.decision.RefundDecisionEngine.Facts;
import com.returna.oraclepossim.service.decision.RefundDecisionEngine.Verdict;
import com.returna.oraclepossim.service.exposure.ExposureClock;
import com.returna.oraclepossim.service.exposure.ExposureProjection;
import com.returna.oraclepossim.service.exposure.ExposureService;
import com.returna.oraclepossim.service.exposure.ScopeProjection;
import com.returna.oraclepossim.service.identity.CurrentEmployee;
import com.returna.oraclepossim.service.restriction.AuthorizationOverride;
import com.returna.oraclepossim.service.restriction.RestrictionPlan;
import com.returna.oraclepossim.service.restriction.RestrictionPolicy;
import com.returna.oraclepossim.service.restriction.RestrictionPolicyEngine;
import com.returna.oraclepossim.service.restriction.RestrictionPolicyEngine.Input;
import com.returna.oraclepossim.service.restriction.RestrictionPolicyEngine.Subject;
import com.returna.oraclepossim.service.restriction.RestrictionPolicyEngine.Trigger;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.StringJoiner;

/**
 * Scores and stores the refund decision inside the caller's transaction.
 * The caller already holds the customer, employee, sale, and return locks.
 * This service does not open another transaction and does not take those locks again.
 */
@Service
public class RefundDecisionService {

    private final ExposureService exposure;
    private final BehaviourFactsAssembler assembler;
    private final BehaviourMath math;
    private final BehaviourEvaluationRepository evaluations;
    private final RefundDecisionRepository decisions;
    private final BehaviourPolicy behaviourPolicy;
    private final ExposureClock clock;
    private final RestrictionPolicy restrictionPolicy;
    private final com.returna.oraclepossim.service.restriction.RestrictionService restrictionService;
    private final CurrentEmployee currentEmployee;

    public RefundDecisionService(ExposureService exposure, BehaviourFactsAssembler assembler, BehaviourMath math,
                                 BehaviourEvaluationRepository evaluations, RefundDecisionRepository decisions,
                                 BehaviourPolicy behaviourPolicy, ExposureClock clock,
                                 RestrictionPolicy restrictionPolicy,
                                 com.returna.oraclepossim.service.restriction.RestrictionService restrictionService,
                                 CurrentEmployee currentEmployee) {
        this.exposure = exposure;
        this.assembler = assembler;
        this.math = math;
        this.evaluations = evaluations;
        this.decisions = decisions;
        this.behaviourPolicy = behaviourPolicy;
        this.clock = clock;
        this.restrictionPolicy = restrictionPolicy;
        this.restrictionService = restrictionService;
        this.currentEmployee = currentEmployee;
    }

    public Assessment assess(RetailTransaction returnTx, AuthorizationResult route, String routeName) {
        ExposureProjection projection = project(returnTx);
        BehaviourEnforcementMode mode = behaviourPolicy.enforcementMode();
        BehaviourResult behaviour = mode == BehaviourEnforcementMode.ENFORCE ? evaluate(returnTx) : null;
        Verdict verdict = RefundDecisionEngine.decide(new Facts(
                route.decision(),
                projection.exceeds(),
                mode,
                behaviour == null ? null : behaviour.recommendation()));
        if (restrictionPolicy.enabled()) {
            Employee actor = currentEmployee.require();
            Long customerId = returnTx.getCustomer() == null ? null : returnTx.getCustomer().getId();
            List<Trigger> triggers = RestrictionPolicyEngine.triggers(
                    restrictionInput(route, projection, behaviour, mode));
            RestrictionPlan plan = restrictionService.plan(
                    customerId, returnTx.getEmployee().getId(), actor.getId(), triggers, projection.amount());
            boolean creating = !plan.creates().isEmpty() || !plan.reactivations().isEmpty();
            if (plan.blocksSettlement()) {
                verdict = holdForExistingRestriction(verdict, plan.existingBlock(), creating);
            } else {
                verdict = AuthorizationOverride.apply(
                        route.decision(), verdict, stopLossWaived(projection, plan), behaviourWaived(mode, behaviour, plan));
            }
            RefundDecision stored = store(returnTx, route, routeName, projection, behaviour, mode, verdict);
            try {
                restrictionService.persist(returnTx, stored, actor, plan);
            } catch (OperationalDecisionException ex) {
                throw ex;
            } catch (RuntimeException ex) {
                throw new OperationalDecisionException(DecisionReasons.RESTRICTION_PERSISTENCE_FAILED, ex);
            }
            return new Assessment(verdict, projection, behaviour, stored);
        }
        RefundDecision stored = store(returnTx, route, routeName, projection, behaviour, mode, verdict);
        return new Assessment(verdict, projection, behaviour, stored);
    }

    /**
     * A pre-existing restriction, or a restriction this decision is about to create, must not
     * settle. A route denial is left as a denial. Creating the restriction does not approve it.
     */
    private static Verdict holdForExistingRestriction(Verdict verdict, boolean existing, boolean creating) {
        if (verdict.outcome() == AuthorizationDecision.DENY || (!existing && !creating)) {
            return verdict;
        }
        if (verdict.outcome() == AuthorizationDecision.APPROVE) {
            List<String> reasons = new ArrayList<>(verdict.reasonCodes());
            reasons.add(DecisionReasons.SCOPE_RESTRICTED);
            return new Verdict(
                    AuthorizationDecision.MANAGER_REVIEW,
                    DecisionReasons.SCOPE_RESTRICTED,
                    reasons,
                    true,
                    DecisionReasons.PRIORITY_STANDARD);
        }
        if (!existing) {
            return verdict;
        }
        List<String> reasons = new ArrayList<>(verdict.reasonCodes());
        if (!reasons.contains(DecisionReasons.SCOPE_RESTRICTED)) {
            reasons.add(DecisionReasons.SCOPE_RESTRICTED);
        }
        return new Verdict(
                verdict.outcome(),
                verdict.governingReason(),
                reasons,
                verdict.managerReviewRequired(),
                verdict.reviewPriority());
    }

    private Input restrictionInput(AuthorizationResult route, ExposureProjection projection,
                                   BehaviourResult behaviour, BehaviourEnforcementMode mode) {
        boolean behavioural = restrictionPolicy.behaviouralRestrictions(mode);
        return new Input(
                true,
                behavioural,
                route.decision(),
                customerSubject(projection, behaviour, behavioural),
                employeeSubject(projection, behaviour, behavioural),
                behaviourPolicy.getManagerAt(),
                behaviourPolicy.getHighPriorityAt(),
                behavioural ? behaviourPolicy.getPolicyVersion() : null,
                projection.policyVersion(),
                projection.currency());
    }

    private static Subject customerSubject(ExposureProjection projection, BehaviourResult behaviour,
                                           boolean behavioural) {
        ScopeProjection customer = projection.customer();
        if (customer == null) {
            return null;
        }
        return new Subject(
                customer.subjectId(),
                behavioural && behaviour != null ? behaviour.customerScore() : null,
                behavioural && behaviour != null ? behaviour.customerRecommendation() : null,
                customer.projected(),
                customer.limit(),
                customer.exceeded());
    }

    private static Subject employeeSubject(ExposureProjection projection, BehaviourResult behaviour,
                                           boolean behavioural) {
        ScopeProjection employee = projection.employee();
        return new Subject(
                employee.subjectId(),
                behavioural && behaviour != null ? behaviour.employeeScore() : null,
                behavioural && behaviour != null ? behaviour.employeeRecommendation() : null,
                employee.projected(),
                employee.limit(),
                employee.exceeded());
    }

    private static boolean stopLossWaived(ExposureProjection projection, RestrictionPlan plan) {
        return !projection.exceeds() || plan.stopLossCovered();
    }

    /**
     * A transaction-level step-up that did not qualify either subject is not a restriction, so a
     * grant does not waive it. A subject whose own score qualified is waived only when the grant
     * covers that reason.
     */
    private static boolean behaviourWaived(BehaviourEnforcementMode mode, BehaviourResult behaviour, RestrictionPlan plan) {
        boolean hold = mode == BehaviourEnforcementMode.ENFORCE
                && behaviour != null
                && (BehaviourIds.MANAGER_APPROVAL_RECOMMENDED.equals(behaviour.recommendation())
                || BehaviourIds.HIGH_PRIORITY_REVIEW.equals(behaviour.recommendation()));
        if (!hold) {
            return true;
        }
        return plan.hasBehaviouralTrigger() && plan.behaviouralTriggersCovered();
    }

    private ExposureProjection project(RetailTransaction returnTx) {
        try {
            return exposure.project(returnTx);
        } catch (ReturnCompletionException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new OperationalDecisionException(DecisionReasons.FINANCIAL_EVALUATION_FAILED, ex);
        }
    }

    /**
     * The return is still {@code PENDING_AUTHORIZATION}. The assembler includes it once,
     * as a candidate, together with committed history visible under the locks already held.
     */
    private BehaviourResult evaluate(RetailTransaction returnTx) {
        try {
            Instant evaluatedAt = clock.instant();
            BehaviourResult result = math.evaluate(assembler.assemble(returnTx, evaluatedAt, clock.zone()));
            evaluations.saveAndFlush(new BehaviourEvaluation(returnTx, result));
            return result;
        } catch (OperationalDecisionException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new OperationalDecisionException(DecisionReasons.BEHAVIOUR_EVALUATION_FAILED, ex);
        }
    }

    private RefundDecision store(RetailTransaction returnTx, AuthorizationResult route, String routeName,
                                 ExposureProjection projection, BehaviourResult behaviour,
                                 BehaviourEnforcementMode mode, Verdict verdict) {
        try {
            RefundDecision row = new RefundDecision(returnTx);
            row.setOutcome(verdict.outcome().name());
            row.setGoverningReason(verdict.governingReason());
            row.setReasonCodes(join(verdict.reasonCodes()));
            row.setMode(mode.name());
            row.setBehaviourApplied(behaviour != null);
            row.setBehaviourPolicyVersion(behaviourPolicy.getPolicyVersion());
            row.setExposurePolicyVersion(projection.policyVersion());
            row.setAuthorizationPolicyVersion(authorizationPolicy(route));
            row.setRouteName(routeName);
            row.setElevatedAt(behaviourPolicy.getElevatedAt());
            row.setManagerAt(behaviourPolicy.getManagerAt());
            row.setHighPriorityAt(behaviourPolicy.getHighPriorityAt());
            row.setManagerReviewRequired(verdict.managerReviewRequired());
            row.setReviewPriority(verdict.reviewPriority());
            row.setDecidedAt(clock.instant());
            row.setCurrency(projection.currency());
            row.setAmount(projection.amount());
            row.setExposureExceeded(projection.exceeds());
            copyCustomer(row, projection.customer());
            copyEmployee(row, projection.employee());
            if (behaviour != null) {
                row.setBehaviourRecommendation(behaviour.recommendation());
                row.setTransactionScore(behaviour.transactionScore());
                row.setCustomerScore(behaviour.customerScore());
                row.setEmployeeScore(behaviour.employeeScore());
            }
            return decisions.saveAndFlush(row);
        } catch (OperationalDecisionException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new OperationalDecisionException(DecisionReasons.DECISION_PERSISTENCE_FAILED, ex);
        }
    }

    private static void copyCustomer(RefundDecision row, ScopeProjection customer) {
        if (customer == null) {
            return;
        }
        row.setCustomerId(customer.subjectId());
        row.setCustomerExposure(customer.projected());
        row.setCustomerLimit(customer.limit());
        row.setCustomerExceeded(customer.exceeded());
        row.setCustomerWindowStart(customer.windowStart());
        row.setCustomerWindowEnd(customer.windowEnd());
        row.setCustomerWindowEndInclusive(customer.windowEndInclusive());
    }

    private static void copyEmployee(RefundDecision row, ScopeProjection employee) {
        row.setEmployeeId(employee.subjectId());
        row.setEmployeeExposure(employee.projected());
        row.setEmployeeLimit(employee.limit());
        row.setEmployeeExceeded(employee.exceeded());
        row.setEmployeeWindowStart(employee.windowStart());
        row.setEmployeeWindowEnd(employee.windowEnd());
        row.setEmployeeWindowEndInclusive(employee.windowEndInclusive());
    }

    private static String authorizationPolicy(AuthorizationResult route) {
        if (route.assessment() == null || route.assessment().policyVersion() == null) {
            return null;
        }
        String version = route.assessment().policyVersion().trim();
        return version.isEmpty() ? null : version;
    }

    private static String join(java.util.List<String> codes) {
        StringJoiner joiner = new StringJoiner(",");
        for (String code : codes) {
            joiner.add(code);
        }
        return joiner.toString();
    }

    public record Assessment(
            Verdict verdict,
            ExposureProjection projection,
            BehaviourResult behaviour,
            RefundDecision stored
    ) {
    }
}
