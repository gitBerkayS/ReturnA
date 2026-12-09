package com.returna.oraclepossim.service.restriction;

import com.returna.oraclepossim.authorization.AuthorizationDecision;
import com.returna.oraclepossim.model.restriction.RestrictionScope;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Decides which subjects a refund decision restricts. It does not score behaviour and it does
 * not read the combined recommendation.
 *
 * <p>A subject is restricted for behaviour only when that subject's own score reaches the
 * configured manager threshold. The transaction score is not a subject. Two elevated scopes
 * that step the recommendation up to a manager hold do not restrict either subject. Two
 * manager-level scopes restrict each subject that independently reached the threshold, and
 * not a subject that is only elevated. High priority is the subject's own score, not the
 * step-up applied to the return.
 *
 * <p>A financial restriction is the subject whose own ceiling was exceeded, and only when the
 * route is not a denial. A denial releases the reservation, so the ceiling breach is not
 * retained. A denial does not erase a behavioural qualification: the subject's score is
 * independent of whether this refund is kept, and the denial itself stays a denial.
 *
 * <p>A route hold, a validation failure, a missing customer, and an operational failure are
 * not inputs. A missing customer skips the customer scope and does not restrict the employee
 * for that absence.
 */
public final class RestrictionPolicyEngine {

    private RestrictionPolicyEngine() {
    }

    public static List<Trigger> triggers(Input input) {
        if (input == null || !input.restrictionEnforced()) {
            return List.of();
        }
        if (input.route() == null) {
            throw new IllegalArgumentException("route decision is required");
        }
        if (input.employee() == null) {
            throw new IllegalArgumentException("employee scope is required");
        }
        boolean retainExposure = input.route() != AuthorizationDecision.DENY;
        List<Trigger> triggers = new ArrayList<>(2);
        if (input.customer() != null) {
            Trigger customer = subject(RestrictionScope.CUSTOMER, input.customer(), input, retainExposure);
            if (customer != null) {
                triggers.add(customer);
            }
        }
        Trigger employee = subject(RestrictionScope.EMPLOYEE, input.employee(), input, retainExposure);
        if (employee != null) {
            triggers.add(employee);
        }
        return List.copyOf(triggers);
    }

    private static Trigger subject(RestrictionScope scope, Subject subject, Input input, boolean retainExposure) {
        boolean financial = retainExposure && subject.exposureExceeded();
        boolean behavioural = input.behaviouralRestrictions()
                && subject.score() != null
                && subject.score() >= input.managerAt();
        if (!financial && !behavioural) {
            return null;
        }
        String reason;
        if (financial && behavioural) {
            reason = RestrictionReasons.BEHAVIOUR_AND_STOP_LOSS;
        } else if (behavioural) {
            reason = subject.score() >= input.highPriorityAt()
                    ? RestrictionReasons.BEHAVIOUR_HIGH_PRIORITY
                    : RestrictionReasons.BEHAVIOUR_MANAGER_THRESHOLD;
        } else {
            reason = RestrictionReasons.STOP_LOSS;
        }
        return new Trigger(
                scope,
                subject.id(),
                reason,
                subject.score(),
                subject.band(),
                subject.exposure(),
                subject.limit(),
                subject.exposureExceeded(),
                input.currency(),
                input.behaviouralRestrictions() ? input.behaviourPolicyVersion() : null,
                input.exposurePolicyVersion(),
                input.managerAt(),
                input.highPriorityAt());
    }

    public record Input(
            boolean restrictionEnforced,
            boolean behaviouralRestrictions,
            AuthorizationDecision route,
            Subject customer,
            Subject employee,
            int managerAt,
            int highPriorityAt,
            String behaviourPolicyVersion,
            String exposurePolicyVersion,
            String currency
    ) {
    }

    public record Subject(
            long id,
            Integer score,
            String band,
            BigDecimal exposure,
            BigDecimal limit,
            boolean exposureExceeded
    ) {
    }

    public record Trigger(
            RestrictionScope scope,
            long subjectId,
            String reason,
            Integer behaviourScore,
            String behaviourBand,
            BigDecimal exposureAmount,
            BigDecimal exposureLimit,
            boolean exposureExceeded,
            String currency,
            String behaviourPolicyVersion,
            String exposurePolicyVersion,
            int managerAt,
            int highPriorityAt
    ) {
    }
}
