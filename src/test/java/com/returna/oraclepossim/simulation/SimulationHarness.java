package com.returna.oraclepossim.simulation;

import com.returna.agent.dto.EvaluationHistory;
import com.returna.agent.dto.EvaluationLine;
import com.returna.agent.dto.EvaluationRequest;
import com.returna.agent.dto.EvaluationResponse;
import com.returna.agent.policy.ReturnaPolicy;
import com.returna.oraclepossim.authorization.AuthorizationDecision;
import com.returna.oraclepossim.model.exposure.ReservationState;
import com.returna.oraclepossim.model.restriction.OperationalRestriction;
import com.returna.oraclepossim.model.restriction.RestrictionScope;
import com.returna.oraclepossim.model.restriction.RestrictionState;
import com.returna.oraclepossim.service.behaviour.BehaviourAttemptStatus;
import com.returna.oraclepossim.service.behaviour.BehaviourInput;
import com.returna.oraclepossim.service.behaviour.BehaviourInput.Attempt;
import com.returna.oraclepossim.service.behaviour.BehaviourMath;
import com.returna.oraclepossim.service.behaviour.BehaviourPolicy;
import com.returna.oraclepossim.service.behaviour.BehaviourResult;
import com.returna.oraclepossim.service.decision.BehaviourEnforcementMode;
import com.returna.oraclepossim.service.decision.DecisionReasons;
import com.returna.oraclepossim.service.decision.RefundDecisionEngine;
import com.returna.oraclepossim.service.decision.RefundDecisionEngine.Facts;
import com.returna.oraclepossim.service.decision.RefundDecisionEngine.Verdict;
import com.returna.oraclepossim.service.exposure.ExposureMath;
import com.returna.oraclepossim.service.exposure.ExposurePolicy;
import com.returna.oraclepossim.service.exposure.ExposureWindows;
import com.returna.oraclepossim.service.exposure.ExposureWindows.ExposureWindow;
import com.returna.oraclepossim.service.restriction.AuthorizationCoverage;
import com.returna.oraclepossim.service.restriction.AuthorizationOverride;
import com.returna.oraclepossim.service.restriction.RestrictionDisposition;
import com.returna.oraclepossim.service.restriction.RestrictionDisposition.ScopeCheck;
import com.returna.oraclepossim.service.restriction.RestrictionPlan;
import com.returna.oraclepossim.service.restriction.RestrictionPolicy;
import com.returna.oraclepossim.service.restriction.RestrictionPolicyEngine;
import com.returna.oraclepossim.service.restriction.RestrictionPolicyEngine.Input;
import com.returna.oraclepossim.service.restriction.RestrictionPolicyEngine.Subject;
import com.returna.oraclepossim.service.restriction.RestrictionPolicyEngine.Trigger;
import com.returna.oraclepossim.service.returns.RefundCalculator;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Replays return sequences through the production scorers and decision engines.
 * State stays in this ledger. Nothing is written to a database.
 *
 * <p>The clock is pinned to UTC so a run does not depend on the machine zone.
 * Production's v1 cashier-day count uses the JVM zone; the window arithmetic here is the same
 * function with UTC supplied. Behavioural scoring receives the same zone.
 *
 * <p>Enforced behaviour is scored while the return is still a candidate, which is when
 * {@code RefundDecisionService} calls {@code BehaviourMath}. Shadow mode decides without that
 * score, then records the score after the return is completed, held, or denied, which is when
 * {@code BehaviourShadowService} reads it. An active restriction is applied before that scoring
 * step, matching {@code RestrictionGuard}: the attempt is kept as blocked and is not evaluated.
 */
public final class SimulationHarness {

    public static final ZoneId ZONE = ZoneOffset.UTC;
    private static final int LEGACY_CASHIER_THRESHOLD = 5;

    private SimulationHarness() {
    }

    public static ScenarioRun run(Scenario scenario, PolicyProfile profile, BehaviourPolicy policy, Limits limits) {
        Ledger ledger = new Ledger();
        BehaviourMath math = new BehaviourMath(policy);
        ReturnaPolicy legacy = new ReturnaPolicy(LEGACY_CASHIER_THRESHOLD);
        for (Command command : scenario.commands()) {
            apply(ledger, command, profile, policy, limits, math, legacy);
        }
        for (InFlight flight : ledger.inflight.values()) {
            ledger.drafts.add(draftFrom(flight, true));
        }
        List<ReturnRecord> records = new ArrayList<>();
        for (Draft draft : ledger.drafts) {
            records.add(draft.freeze());
        }
        List<String> states = new ArrayList<>();
        for (OperationalRestriction row : ledger.restrictions.values()) {
            states.add(row.getScopeType() + " " + row.getSubjectId()
                    + " cycle " + row.getCycle()
                    + " " + row.getState()
                    + " " + row.currentReason()
                    + " remaining " + (row.getRemainingAmount() == null ? "none" : row.getRemainingAmount().toPlainString()));
        }
        return new ScenarioRun(scenario, profile, policy.getPolicyVersion(), limits, records, ledger.trace, states,
                ledger.grantsAccepted, ledger.managerApprovals, ledger.managerDenials, ledger.managerBlocked);
    }

    private static void apply(Ledger ledger, Command command, PolicyProfile profile, BehaviourPolicy policy,
                              Limits limits, BehaviourMath math, ReturnaPolicy legacy) {
        if (command instanceof ReturnStep step) {
            open(ledger, step, profile, policy, limits, math, legacy, step.reserveOnly());
        } else if (command instanceof ReplayStep replay) {
            replay(ledger, replay, profile, policy, limits, math, legacy);
        } else if (command instanceof RecoverStep recover) {
            recover(ledger, recover.at());
        } else if (command instanceof ManagerStep manager) {
            manager(ledger, manager, profile, limits);
        } else if (command instanceof GrantStep grant) {
            grant(ledger, grant, profile, limits);
        } else if (command instanceof MaintainStep maintain) {
            maintain(ledger, maintain, profile);
        } else if (command instanceof ConcurrentStep concurrent) {
            List<InFlight> reserved = new ArrayList<>();
            for (ReturnStep step : concurrent.steps()) {
                InFlight flight = open(ledger, step, profile, policy, limits, math, legacy, true);
                if (flight != null) {
                    reserved.add(flight);
                }
            }
            for (InFlight flight : reserved) {
                ledger.inflight.remove(flight.id);
                decide(ledger, flight.step, flight.id, flight.step.at(), profile, policy, limits, math, legacy);
            }
        } else {
            throw new IllegalArgumentException("unsupported command " + command.getClass().getName());
        }
    }

    private static InFlight open(Ledger ledger, ReturnStep step, PolicyProfile profile, BehaviourPolicy policy,
                                 Limits limits, BehaviourMath math, ReturnaPolicy legacy, boolean reserveOnly) {
        long id = ledger.nextId++;
        if (profile.restrictions() && blockedBeforeScore(ledger, step)) {
            Draft draft = new Draft(id, step);
            draft.blockedBeforeScore = true;
            draft.governingReason = "SCOPE_RESTRICTED";
            ledger.drafts.add(draft);
            ledger.trace.add(step.at() + " return " + id + " BLOCKED_BEFORE_SCORE");
            return null;
        }
        if (!takeStock(ledger, step)) {
            Draft draft = new Draft(id, step);
            draft.quantityRejected = true;
            draft.governingReason = "QUANTITY";
            ledger.drafts.add(draft);
            ledger.trace.add(step.at() + " return " + id + " QUANTITY");
            return null;
        }
        Reservation reservation = reserve(id, step, step.at());
        ledger.reservations.put(id, reservation);
        InFlight flight = new InFlight(id, step, reservation);
        if (reserveOnly) {
            ledger.inflight.put(id, flight);
            ledger.trace.add(step.at() + " return " + id + " RESERVED");
            return flight;
        }
        decide(ledger, step, id, step.at(), profile, policy, limits, math, legacy);
        return null;
    }

    private static void replay(Ledger ledger, ReplayStep replay, PolicyProfile profile, BehaviourPolicy policy,
                               Limits limits, BehaviourMath math, ReturnaPolicy legacy) {
        if (ledger.inflight.isEmpty()) {
            ledger.trace.add(replay.at() + " DUPLICATE");
            return;
        }
        long id = ledger.inflight.keySet().iterator().next();
        InFlight flight = ledger.inflight.remove(id);
        decide(ledger, flight.step, flight.id, replay.at(), profile, policy, limits, math, legacy);
    }

    private static void recover(Ledger ledger, Instant at) {
        if (ledger.inflight.isEmpty()) {
            ledger.trace.add(at + " RECOVER_NONE");
            return;
        }
        long id = ledger.inflight.keySet().iterator().next();
        InFlight flight = ledger.inflight.remove(id);
        release(ledger, flight.reservation);
        ledger.trace.add(at + " return " + id + " RECOVERED");
    }

    private static void decide(Ledger ledger, ReturnStep step, long id, Instant at, PolicyProfile profile,
                               BehaviourPolicy policy, Limits limits, BehaviourMath math, ReturnaPolicy legacyPolicy) {
        Attempt candidate = attempt(step, id, BehaviourAttemptStatus.CANDIDATE, at);
        List<Attempt> visible = new ArrayList<>(ledger.attempts.values());
        visible.add(candidate);
        BehaviourResult behaviour = math.evaluate(new BehaviourInput(
                at, ZONE, id, step.customerId(), step.employeeId(), visible, List.of()));
        EvaluationResponse legacy = legacyPolicy.evaluate(legacyRequest(ledger, step, id, at));
        ExposureView exposure = project(ledger, step, id, at, limits);
        boolean mathExceeded = exposure.customerExceeded || exposure.employeeExceeded;
        boolean enforcedExceeded = profile.exposure() && mathExceeded;
        AuthorizationDecision route = route(step, profile, legacy);
        Verdict verdict = RefundDecisionEngine.decide(new Facts(
                route, enforcedExceeded, profile.behaviour(), behaviour.recommendation()));
        String created = "";
        if (profile.restrictions()) {
            List<Trigger> triggers = RestrictionPolicyEngine.triggers(restrictionInput(
                    step, route, behaviour, exposure, policy, limits, profile));
            List<ScopeCheck> scopes = scopes(ledger, step);
            RestrictionPlan plan = RestrictionDisposition.evaluate(scopes, triggers, step.amount(), at);
            boolean creating = !plan.creates().isEmpty() || !plan.reactivations().isEmpty();
            if (plan.blocksSettlement()) {
                verdict = holdForRestriction(verdict, plan.existingBlock(), creating);
            } else {
                verdict = AuthorizationOverride.apply(
                        route, verdict, !enforcedExceeded || plan.stopLossCovered(), behaviourWaived(profile, behaviour, plan));
            }
            created = persistRestrictions(ledger, triggers, plan, at);
        }
        Reservation reservation = ledger.reservations.get(id);
        BehaviourAttemptStatus status;
        if (verdict.outcome() == AuthorizationDecision.APPROVE) {
            if (profile.restrictions()) {
                consume(ledger, step.customerId(), step.employeeId(), step.amount(), at);
            }
            reservation.state = ReservationState.SETTLED;
            reservation.settledAt = at;
            status = BehaviourAttemptStatus.COMPLETED;
        } else if (verdict.outcome() == AuthorizationDecision.DENY) {
            release(ledger, reservation);
            status = BehaviourAttemptStatus.DENIED;
        } else {
            status = BehaviourAttemptStatus.PENDING_MANAGER;
        }
        Attempt stored = attempt(step, id, status, at);
        ledger.attempts.put(id, stored);
        Draft draft = new Draft(id, step);
        draft.at = at;
        draft.scored = true;
        draft.unattended = verdict.outcome();
        draft.governingReason = verdict.governingReason();
        draft.settled = verdict.outcome() == AuthorizationDecision.APPROVE;
        draft.transactionScore = behaviour.transactionScore();
        draft.customerScore = behaviour.customerScore();
        draft.employeeScore = behaviour.employeeScore();
        draft.recommendation = behaviour.recommendation();
        draft.legacyScore = legacy.score();
        draft.legacyDecision = legacy.decision();
        draft.customerExceeded = exposure.customerExceeded;
        draft.employeeExceeded = exposure.employeeExceeded;
        draft.customerExposure = exposure.customerExposure;
        draft.employeeExposure = exposure.employeeExposure;
        draft.contributions = contributions(behaviour);
        draft.restrictionsCreated = created;
        draft.stored = stored;
        if (profile.behaviour() == BehaviourEnforcementMode.SHADOW) {
            overwriteRecordedScore(draft, math.evaluate(new BehaviourInput(
                    at, ZONE, id, step.customerId(), step.employeeId(),
                    new ArrayList<>(ledger.attempts.values()), List.of())));
        }
        ledger.drafts.add(draft);
        ledger.byId.put(id, draft);
        ledger.trace.add(at + " return " + id + " " + verdict.outcome()
                + " " + verdict.governingReason()
                + " behaviour " + behaviour.recommendation()
                + " tx " + behaviour.transactionScore()
                + " customer " + behaviour.customerScore()
                + " employee " + behaviour.employeeScore()
                + " legacy " + legacy.score() + "/" + legacy.decision()
                + " exposure " + exposure.customerExposure + "/" + exposure.employeeExposure);
    }

    private static AuthorizationDecision route(ReturnStep step, PolicyProfile profile, EvaluationResponse legacy) {
        if (step.route() == RouteOverride.AGENT_UNAVAILABLE) {
            return AuthorizationDecision.MANAGER_REVIEW;
        }
        if (profile.legacyRoute()) {
            return switch (legacy.decision()) {
                case "APPROVE" -> AuthorizationDecision.APPROVE;
                case "MANAGER_REVIEW" -> AuthorizationDecision.MANAGER_REVIEW;
                case "DENY" -> AuthorizationDecision.DENY;
                default -> throw new IllegalStateException(legacy.decision());
            };
        }
        return AuthorizationDecision.APPROVE;
    }

    /**
     * Same branch as {@code RefundDecisionService}: a new restriction does not rewrite a hold
     * that the engine already chose, and an existing block turns an approval into
     * {@code SCOPE_RESTRICTED}. A route denial stays a denial.
     */
    private static Verdict holdForRestriction(Verdict verdict, boolean existing, boolean creating) {
        if (verdict.outcome() == AuthorizationDecision.DENY || (!existing && !creating)) {
            return verdict;
        }
        if (verdict.outcome() == AuthorizationDecision.APPROVE) {
            List<String> reasons = new ArrayList<>(verdict.reasonCodes());
            reasons.add(DecisionReasons.SCOPE_RESTRICTED);
            return new Verdict(AuthorizationDecision.MANAGER_REVIEW, DecisionReasons.SCOPE_RESTRICTED,
                    reasons, true, DecisionReasons.PRIORITY_STANDARD);
        }
        if (!existing) {
            return verdict;
        }
        List<String> reasons = new ArrayList<>(verdict.reasonCodes());
        if (!reasons.contains(DecisionReasons.SCOPE_RESTRICTED)) {
            reasons.add(DecisionReasons.SCOPE_RESTRICTED);
        }
        return new Verdict(verdict.outcome(), verdict.governingReason(), reasons,
                verdict.managerReviewRequired(), verdict.reviewPriority());
    }

    private static boolean behaviourWaived(PolicyProfile profile, BehaviourResult behaviour, RestrictionPlan plan) {
        boolean hold = profile.behaviour() == BehaviourEnforcementMode.ENFORCE
                && (com.returna.oraclepossim.service.behaviour.BehaviourIds.MANAGER_APPROVAL_RECOMMENDED.equals(behaviour.recommendation())
                || com.returna.oraclepossim.service.behaviour.BehaviourIds.HIGH_PRIORITY_REVIEW.equals(behaviour.recommendation()));
        if (!hold) {
            return true;
        }
        return plan.hasBehaviouralTrigger() && plan.behaviouralTriggersCovered();
    }

    private static Input restrictionInput(ReturnStep step, AuthorizationDecision route, BehaviourResult behaviour,
                                          ExposureView exposure, BehaviourPolicy policy, Limits limits,
                                          PolicyProfile profile) {
        boolean behavioural = profile.behaviour() == BehaviourEnforcementMode.ENFORCE;
        Subject customer = step.customerId() == null ? null : new Subject(
                step.customerId(),
                behavioural ? behaviour.customerScore() : null,
                behavioural ? behaviour.customerRecommendation() : null,
                exposure.customerExposure,
                limits.customerLimit(),
                exposure.customerExceeded);
        Subject employee = new Subject(
                step.employeeId(),
                behavioural ? behaviour.employeeScore() : null,
                behavioural ? behaviour.employeeRecommendation() : null,
                exposure.employeeExposure,
                limits.employeeLimit(),
                exposure.employeeExceeded);
        return new Input(true, behavioural, route, customer, employee,
                policy.getManagerAt(), policy.getHighPriorityAt(),
                behavioural ? policy.getPolicyVersion() : null,
                ExposurePolicy.DEFAULT_VERSION, "CAD");
    }

    private static List<ScopeCheck> scopes(Ledger ledger, ReturnStep step) {
        List<ScopeCheck> scopes = new ArrayList<>(2);
        if (step.customerId() != null) {
            scopes.add(new ScopeCheck(RestrictionScope.CUSTOMER, step.customerId(),
                    ledger.restrictions.get(key(RestrictionScope.CUSTOMER, step.customerId()))));
        }
        scopes.add(new ScopeCheck(RestrictionScope.EMPLOYEE, step.employeeId(),
                ledger.restrictions.get(key(RestrictionScope.EMPLOYEE, step.employeeId()))));
        return scopes;
    }

    private static String persistRestrictions(Ledger ledger, List<Trigger> triggers, RestrictionPlan plan, Instant at) {
        List<String> created = new ArrayList<>();
        for (Trigger trigger : plan.creates()) {
            OperationalRestriction row = new OperationalRestriction(
                    trigger.scope(), trigger.subjectId(), trigger.reason(), null, null,
                    trigger.behaviourScore(), trigger.behaviourBand(),
                    moneyOrNull(trigger.exposureAmount()), moneyOrNull(trigger.exposureLimit()),
                    trigger.exposureExceeded(), "CAD", trigger.behaviourPolicyVersion(),
                    trigger.exposurePolicyVersion(), RestrictionPolicy.DEFAULT_VERSION,
                    trigger.managerAt(), trigger.highPriorityAt(), at);
            ledger.restrictions.put(key(trigger.scope(), trigger.subjectId()), row);
            created.add(trigger.scope() + ":" + trigger.reason());
        }
        for (Trigger trigger : plan.reactivations()) {
            OperationalRestriction row = ledger.restrictions.get(key(trigger.scope(), trigger.subjectId()));
            if (row != null && row.getState() == RestrictionState.AUTHORIZED
                    && !AuthorizationCoverage.covers(row.currentReason(), trigger.reason())) {
                row.reactivate(trigger.reason());
                created.add(trigger.scope() + ":REACTIVATED:" + trigger.reason());
            }
        }
        if (created.isEmpty() && !triggers.isEmpty() && plan.creates().isEmpty()) {
            return "";
        }
        return String.join(",", created);
    }

    private static void manager(Ledger ledger, ManagerStep step, PolicyProfile profile, Limits limits) {
        Draft draft = latestHeld(ledger);
        if (step.when() == When.IF_HELD && (draft == null || draft.unattended != AuthorizationDecision.MANAGER_REVIEW || draft.settled)) {
            ledger.trace.add(step.at() + " MANAGER_SKIPPED");
            return;
        }
        if (draft == null || draft.stored == null) {
            ledger.trace.add(step.at() + " MANAGER_NONE");
            return;
        }
        Reservation reservation = ledger.reservations.get(draft.returnId);
        if (reservation == null || reservation.state != ReservationState.RESERVED) {
            ledger.trace.add(step.at() + " MANAGER_NONE");
            return;
        }
        if (step.action() == ManagerAction.DENY) {
            release(ledger, reservation);
            Attempt denied = replace(draft.stored, BehaviourAttemptStatus.DENIED, step.at());
            ledger.attempts.put(draft.returnId, denied);
            draft.stored = denied;
            draft.managerDenied = true;
            draft.settled = false;
            ledger.managerDenials++;
            ledger.trace.add(step.at() + " manager DENY return " + draft.returnId);
            return;
        }
        if (step.managerId() == reservation.employeeId) {
            draft.managerBlocked = true;
            ledger.managerBlocked++;
            ledger.trace.add(step.at() + " manager SEPARATION return " + draft.returnId);
            return;
        }
        if (profile.restrictions() && blocked(ledger, draft.stored.customerId(), reservation.employeeId, step.managerId(), reservation.amount, step.at())) {
            draft.managerBlocked = true;
            ledger.managerBlocked++;
            ledger.trace.add(step.at() + " manager BLOCKED return " + draft.returnId);
            return;
        }
        if (profile.restrictions()) {
            consume(ledger, draft.stored.customerId(), reservation.employeeId, reservation.amount, step.at());
        }
        reservation.state = ReservationState.SETTLED;
        reservation.settledAt = step.at();
        Attempt approved = replace(draft.stored, BehaviourAttemptStatus.COMPLETED, draft.stored.decisionAt());
        ledger.attempts.put(draft.returnId, approved);
        draft.stored = approved;
        draft.settled = true;
        draft.managerApproved = true;
        ledger.managerApprovals++;
        ledger.trace.add(step.at() + " manager APPROVE return " + draft.returnId);
    }

    private static void grant(Ledger ledger, GrantStep step, PolicyProfile profile, Limits limits) {
        if (!profile.restrictions()) {
            ledger.trace.add(step.at() + " GRANT_SKIPPED restrictions-off");
            return;
        }
        if (step.scope() == RestrictionScope.EMPLOYEE && step.subjectId() == step.managerId()) {
            ledger.trace.add(step.at() + " GRANT_SEPARATION");
            return;
        }
        OperationalRestriction row = ledger.restrictions.get(key(step.scope(), step.subjectId()));
        if (row == null) {
            ledger.trace.add(step.at() + " GRANT_NONE");
            return;
        }
        if (step.amount().signum() <= 0 || step.amount().compareTo(limits.grantMax()) > 0) {
            ledger.trace.add(step.at() + " GRANT_REFUSED");
            return;
        }
        if (row.usable(step.at(), null)) {
            ledger.trace.add(step.at() + " GRANT_ALREADY");
            return;
        }
        row.grant(step.amount(), step.at(), step.at().plus(limits.grantTtl()), null, "simulation grant");
        ledger.grantsAccepted++;
        ledger.trace.add(step.at() + " GRANT " + step.scope() + " " + step.subjectId()
                + " " + step.amount().toPlainString());
    }

    private static void maintain(Ledger ledger, MaintainStep step, PolicyProfile profile) {
        if (!profile.restrictions()) {
            ledger.trace.add(step.at() + " MAINTAIN_SKIPPED");
            return;
        }
        OperationalRestriction row = ledger.restrictions.get(key(step.scope(), step.subjectId()));
        if (row == null) {
            ledger.trace.add(step.at() + " MAINTAIN_NONE");
            return;
        }
        row.maintain("simulation maintain");
        ledger.trace.add(step.at() + " MAINTAIN " + step.scope() + " " + step.subjectId());
    }

    /**
     * Same gate as {@code RestrictionGuard} before reserve and before {@code RefundDecisionService}.
     * The cashier is the actor, so the customer and the opener are the scopes that can refuse the attempt.
     * A grant that still covers the amount does not refuse it. The return that creates a restriction
     * has already been scored; this check applies only to a later attempt.
     */
    private static boolean blockedBeforeScore(Ledger ledger, ReturnStep step) {
        if (step.customerId() != null
                && blocks(ledger.restrictions.get(key(RestrictionScope.CUSTOMER, step.customerId())),
                step.amount(), step.at())) {
            return true;
        }
        return blocks(ledger.restrictions.get(key(RestrictionScope.EMPLOYEE, step.employeeId())),
                step.amount(), step.at());
    }

    private static void overwriteRecordedScore(Draft draft, BehaviourResult recorded) {
        draft.transactionScore = recorded.transactionScore();
        draft.customerScore = recorded.customerScore();
        draft.employeeScore = recorded.employeeScore();
        draft.recommendation = recorded.recommendation();
        draft.contributions = contributions(recorded);
    }

    private static boolean blocked(Ledger ledger, Long customerId, long employeeId, long managerId,
                                   BigDecimal amount, Instant at) {
        if (customerId != null && blocks(ledger.restrictions.get(key(RestrictionScope.CUSTOMER, customerId)), amount, at)) {
            return true;
        }
        if (blocks(ledger.restrictions.get(key(RestrictionScope.EMPLOYEE, employeeId)), amount, at)) {
            return true;
        }
        return managerId != employeeId
                && blocks(ledger.restrictions.get(key(RestrictionScope.EMPLOYEE, managerId)), amount, at);
    }

    private static boolean blocks(OperationalRestriction row, BigDecimal amount, Instant at) {
        return row != null && row.blocks(at, amount);
    }

    private static void consume(Ledger ledger, Long customerId, long employeeId, BigDecimal amount, Instant at) {
        List<OperationalRestriction> rows = new ArrayList<>(2);
        if (customerId != null) {
            OperationalRestriction row = ledger.restrictions.get(key(RestrictionScope.CUSTOMER, customerId));
            if (row != null) {
                rows.add(row);
            }
        }
        OperationalRestriction employee = ledger.restrictions.get(key(RestrictionScope.EMPLOYEE, employeeId));
        if (employee != null) {
            rows.add(employee);
        }
        for (OperationalRestriction row : rows) {
            if (row.getState() != RestrictionState.AUTHORIZED) {
                continue;
            }
            if (!row.usable(at, amount)) {
                throw new IllegalStateException("settled a return the grant cannot cover");
            }
            row.consume(amount);
        }
    }

    private static ExposureView project(Ledger ledger, ReturnStep step, long id, Instant at, Limits limits) {
        ExposureWindow customerWindow = ExposureWindows.customer(at);
        ExposureWindow employeeWindow = ExposureWindows.employeeDay(at, ZONE);
        BigDecimal employeeSettled = settled(ledger, id, employeeWindow, row -> row.employeeId == step.employeeId());
        BigDecimal employeePrior = priorReserved(ledger, id, row -> row.employeeId == step.employeeId());
        BigDecimal employeeProjected = ExposureMath.project(employeeSettled, employeePrior, step.amount());
        boolean employeeExceeded = ExposureMath.exceeds(employeeProjected, limits.employeeLimit());
        if (step.customerId() == null) {
            return new ExposureView(RefundCalculator.money(BigDecimal.ZERO), false, employeeProjected, employeeExceeded);
        }
        BigDecimal customerSettled = settled(ledger, id, customerWindow, row -> step.customerId().equals(row.customerId));
        BigDecimal customerPrior = priorReserved(ledger, id, row -> step.customerId().equals(row.customerId));
        BigDecimal customerProjected = ExposureMath.project(customerSettled, customerPrior, step.amount());
        boolean customerExceeded = ExposureMath.exceeds(customerProjected, limits.customerLimit());
        return new ExposureView(customerProjected, customerExceeded, employeeProjected, employeeExceeded);
    }

    private static BigDecimal settled(Ledger ledger, long currentId, ExposureWindow window, SubjectMatch match) {
        BigDecimal sum = RefundCalculator.money(BigDecimal.ZERO);
        for (Reservation row : ledger.reservations.values()) {
            if (row.id == currentId || row.state != ReservationState.SETTLED || !match.test(row)) {
                continue;
            }
            if (!window.contains(row.settledAt)) {
                continue;
            }
            sum = RefundCalculator.money(sum.add(row.amount));
        }
        return sum;
    }

    private static BigDecimal priorReserved(Ledger ledger, long currentId, SubjectMatch match) {
        Reservation current = ledger.reservations.get(currentId);
        BigDecimal sum = RefundCalculator.money(BigDecimal.ZERO);
        for (Reservation row : ledger.reservations.values()) {
            if (row.id == currentId || row.state != ReservationState.RESERVED || !match.test(row)) {
                continue;
            }
            if (!isPrior(row, current)) {
                continue;
            }
            sum = RefundCalculator.money(sum.add(row.amount));
        }
        return sum;
    }

    private static boolean isPrior(Reservation row, Reservation current) {
        int byTime = row.reservedAt.compareTo(current.reservedAt);
        if (byTime < 0) {
            return true;
        }
        if (byTime > 0) {
            return false;
        }
        return row.id < current.id;
    }

    private static EvaluationRequest legacyRequest(Ledger ledger, ReturnStep step, long id, Instant at) {
        List<Attempt> completed = ledger.attempts.values().stream()
                .filter(attempt -> attempt.status() == BehaviourAttemptStatus.COMPLETED)
                .filter(attempt -> attempt.returnId() != id)
                .toList();
        int cashier = cashierToday(completed, step, at);
        EvaluationHistory history;
        if (step.customerId() == null) {
            history = new EvaluationHistory(0, 0, 0, null, cashier);
        } else {
            List<BigDecimal> refunds = new ArrayList<>();
            int recent = 0;
            int sameSku = 0;
            Instant cutoff = step.returnAt().minus(90, ChronoUnit.DAYS);
            for (Attempt prior : completed) {
                if (!step.customerId().equals(prior.customerId())) {
                    continue;
                }
                refunds.add(prior.amount());
                if (prior.skus().contains(step.sku())) {
                    sameSku++;
                }
                Instant occurred = prior.returnOccurredAt();
                if (occurred != null && !occurred.isBefore(cutoff) && !occurred.isAfter(step.returnAt())) {
                    recent++;
                }
            }
            history = new EvaluationHistory(recent, sameSku, refunds.size(), median(refunds), cashier);
        }
        String condition = step.damaged() ? "DAMAGED" : step.openedOrUsed() ? "OPENED" : "NEW";
        String reason = step.wrongItem() ? "WRONG_ITEM" : step.damaged() ? "DAMAGED" : "CHANGED_MIND";
        EvaluationLine line = new EvaluationLine(1L, 1L, step.sku(), BigDecimal.ONE, step.amount(), step.amount(),
                step.amount(), reason, condition, step.highRisk() ? "HIGH" : "NORMAL");
        return new EvaluationRequest(id, 1L, step.saleId(), step.saleAt(), step.returnAt(), step.customerId(),
                "001", "employee-" + step.employeeId(), step.amount(), "CAD", step.refundTender().name(),
                List.of(line), history);
    }

    private static int cashierToday(List<Attempt> completed, ReturnStep step, Instant at) {
        LocalDate day = LocalDate.ofInstant(step.returnAt(), ZONE);
        Instant start = day.atStartOfDay(ZONE).toInstant();
        Instant end = day.plusDays(1).atStartOfDay(ZONE).toInstant();
        int count = 0;
        for (Attempt prior : completed) {
            if (prior.openerEmployeeId() != step.employeeId()) {
                continue;
            }
            Instant occurred = prior.returnOccurredAt();
            if (occurred != null && !occurred.isBefore(start) && occurred.isBefore(end)) {
                count++;
            }
        }
        return count;
    }

    private static BigDecimal median(List<BigDecimal> values) {
        if (values.isEmpty()) {
            return null;
        }
        List<BigDecimal> sorted = new ArrayList<>(values);
        sorted.sort(Comparator.naturalOrder());
        int middle = sorted.size() / 2;
        if (sorted.size() % 2 == 1) {
            return RefundCalculator.money(sorted.get(middle));
        }
        BigDecimal average = sorted.get(middle - 1).add(sorted.get(middle))
                .divide(new BigDecimal("2"), 2, RoundingMode.HALF_UP);
        return RefundCalculator.money(average);
    }

    private static Attempt attempt(ReturnStep step, long id, BehaviourAttemptStatus status, Instant decisionAt) {
        return new Attempt(id, step.customerId(), step.employeeId(), step.saleId(), decisionAt, status, step.amount(),
                step.saleTender(), step.refundTender(), List.of(step.sku()), List.of(),
                step.openedOrUsed(), step.damaged(), step.wrongItem(), step.highRisk(),
                step.saleAt(), step.returnAt());
    }

    private static Attempt replace(Attempt old, BehaviourAttemptStatus status, Instant decisionAt) {
        return new Attempt(old.returnId(), old.customerId(), old.openerEmployeeId(), old.originalSaleId(),
                decisionAt, status, old.amount(), old.saleTender(), old.refundTender(), old.skus(),
                old.activityEventIds(), old.openedOrUsed(), old.damaged(), old.wrongItem(), old.highRiskCategory(),
                old.saleOccurredAt(), old.returnOccurredAt());
    }

    private static String contributions(BehaviourResult result) {
        List<String> parts = new ArrayList<>();
        for (var row : result.contributions()) {
            if (row.includedPoints() > 0) {
                parts.add(row.scope() + " " + row.anomalyId() + " " + row.includedPoints());
            }
        }
        parts.sort(Comparator.naturalOrder());
        return String.join(", ", parts);
    }

    private static boolean takeStock(Ledger ledger, ReturnStep step) {
        String stockKey = step.saleId() + "|" + step.sku();
        ledger.stock.putIfAbsent(stockKey, step.stock());
        int left = ledger.stock.get(stockKey);
        if (left < step.quantity()) {
            return false;
        }
        ledger.stock.put(stockKey, left - step.quantity());
        return true;
    }

    private static Reservation reserve(long id, ReturnStep step, Instant at) {
        Reservation reservation = new Reservation();
        reservation.id = id;
        reservation.customerId = step.customerId();
        reservation.employeeId = step.employeeId();
        reservation.stockKey = step.saleId() + "|" + step.sku();
        reservation.quantity = step.quantity();
        reservation.amount = step.amount();
        reservation.state = ReservationState.RESERVED;
        reservation.reservedAt = at;
        return reservation;
    }

    private static void release(Ledger ledger, Reservation reservation) {
        if (reservation.state == ReservationState.SETTLED) {
            throw new IllegalStateException("settled exposure cannot be released");
        }
        if (reservation.state == ReservationState.RELEASED) {
            return;
        }
        reservation.state = ReservationState.RELEASED;
        ledger.stock.merge(reservation.stockKey, reservation.quantity, Integer::sum);
    }

    private static Draft latestHeld(Ledger ledger) {
        Draft found = null;
        for (Draft draft : ledger.drafts) {
            if (draft.scored && draft.unattended == AuthorizationDecision.MANAGER_REVIEW && !draft.settled && !draft.managerDenied) {
                found = draft;
            }
        }
        return found;
    }

    private static Draft draftFrom(InFlight flight, boolean inFlight) {
        Draft draft = new Draft(flight.id, flight.step);
        draft.inFlight = inFlight;
        draft.governingReason = "IN_FLIGHT";
        return draft;
    }

    private static String key(RestrictionScope scope, long subjectId) {
        return scope + ":" + subjectId;
    }

    private static BigDecimal moneyOrNull(BigDecimal amount) {
        return amount == null ? null : RefundCalculator.money(amount);
    }

    private interface SubjectMatch {
        boolean test(Reservation reservation);
    }

    private static final class Ledger {
        private long nextId = 1;
        private final Map<Long, Attempt> attempts = new LinkedHashMap<>();
        private final Map<Long, Reservation> reservations = new LinkedHashMap<>();
        private final Map<String, Integer> stock = new TreeMap<>();
        private final Map<String, OperationalRestriction> restrictions = new LinkedHashMap<>();
        private final Map<Long, InFlight> inflight = new LinkedHashMap<>();
        private final List<Draft> drafts = new ArrayList<>();
        private final Map<Long, Draft> byId = new LinkedHashMap<>();
        private final List<String> trace = new ArrayList<>();
        private int grantsAccepted;
        private int managerApprovals;
        private int managerDenials;
        private int managerBlocked;
    }

    private static final class Reservation {
        private long id;
        private Long customerId;
        private long employeeId;
        private String stockKey;
        private int quantity;
        private BigDecimal amount;
        private ReservationState state;
        private Instant reservedAt;
        private Instant settledAt;
    }

    private static final class InFlight {
        private final long id;
        private final ReturnStep step;
        private final Reservation reservation;

        private InFlight(long id, ReturnStep step, Reservation reservation) {
            this.id = id;
            this.step = step;
            this.reservation = reservation;
        }
    }

    private static final class ExposureView {
        private final BigDecimal customerExposure;
        private final boolean customerExceeded;
        private final BigDecimal employeeExposure;
        private final boolean employeeExceeded;

        private ExposureView(BigDecimal customerExposure, boolean customerExceeded,
                             BigDecimal employeeExposure, boolean employeeExceeded) {
            this.customerExposure = customerExposure;
            this.customerExceeded = customerExceeded;
            this.employeeExposure = employeeExposure;
            this.employeeExceeded = employeeExceeded;
        }
    }

    private static final class Draft {
        private final long returnId;
        private final GroundTruth role;
        private final BigDecimal amount;
        private Instant at;
        private boolean scored;
        private boolean quantityRejected;
        private boolean blockedBeforeScore;
        private boolean inFlight;
        private AuthorizationDecision unattended;
        private String governingReason = "";
        private boolean settled;
        private boolean managerApproved;
        private boolean managerDenied;
        private boolean managerBlocked;
        private int transactionScore;
        private Integer customerScore;
        private int employeeScore;
        private String recommendation = "";
        private int legacyScore;
        private String legacyDecision = "";
        private boolean customerExceeded;
        private boolean employeeExceeded;
        private BigDecimal customerExposure = RefundCalculator.money(BigDecimal.ZERO);
        private BigDecimal employeeExposure = RefundCalculator.money(BigDecimal.ZERO);
        private String contributions = "";
        private String restrictionsCreated = "";
        private Attempt stored;

        private Draft(long returnId, ReturnStep step) {
            this.returnId = returnId;
            this.role = step.role();
            this.amount = step.amount();
            this.at = step.at();
        }

        private ReturnRecord freeze() {
            return new ReturnRecord(returnId, role, at, amount, scored, quantityRejected, blockedBeforeScore,
                    inFlight, unattended,
                    governingReason, settled, managerApproved, managerDenied, managerBlocked, transactionScore,
                    customerScore, employeeScore, recommendation, legacyScore, legacyDecision, customerExceeded,
                    employeeExceeded, customerExposure, employeeExposure, contributions, restrictionsCreated);
        }
    }
}
