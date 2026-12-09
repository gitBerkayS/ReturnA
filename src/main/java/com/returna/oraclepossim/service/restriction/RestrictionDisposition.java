package com.returna.oraclepossim.service.restriction;

import com.returna.oraclepossim.model.restriction.OperationalRestriction;
import com.returna.oraclepossim.model.restriction.RestrictionScope;
import com.returna.oraclepossim.model.restriction.RestrictionState;
import com.returna.oraclepossim.service.restriction.RestrictionPolicyEngine.Trigger;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Decides what this refund does to each existing scope. An active row is left as it is.
 * A grant that still covers the new reason is left as it is. A grant that does not cover the
 * new reason starts the next cycle on the same row. The first cycle's evidence columns are
 * not part of this decision.
 */
public final class RestrictionDisposition {

    private RestrictionDisposition() {
    }

    public record ScopeCheck(RestrictionScope scope, long subjectId, OperationalRestriction row) {
    }

    public static RestrictionPlan evaluate(List<ScopeCheck> scopes, List<Trigger> triggers,
                                           BigDecimal amount, Instant now) {
        List<Trigger> safeTriggers = triggers == null ? List.of() : triggers;
        boolean blocks = false;
        boolean existingBlock = false;
        List<Trigger> creates = new ArrayList<>();
        List<Trigger> reactivations = new ArrayList<>();
        if (scopes != null) {
            for (ScopeCheck scope : scopes) {
                Trigger trigger = match(safeTriggers, scope.scope(), scope.subjectId());
                OperationalRestriction row = scope.row();
                if (row == null) {
                    if (trigger != null) {
                        blocks = true;
                        creates.add(trigger);
                    }
                    continue;
                }
                if (row.getState() == RestrictionState.AUTHORIZED && trigger != null
                        && !AuthorizationCoverage.covers(row.currentReason(), trigger.reason())) {
                    blocks = true;
                    reactivations.add(trigger);
                    continue;
                }
                if (row.blocks(now, amount)) {
                    blocks = true;
                    existingBlock = true;
                }
            }
        }
        boolean stopLossCovered = safeTriggers.stream()
                .filter(Trigger::exposureExceeded)
                .allMatch(trigger -> covered(scopes, trigger, amount, now));
        List<Trigger> behavioural = safeTriggers.stream()
                .filter(trigger -> AuthorizationCoverage.behavioural(trigger.reason()))
                .toList();
        boolean behaviouralCovered = behavioural.stream()
                .allMatch(trigger -> covered(scopes, trigger, amount, now));
        return new RestrictionPlan(blocks, existingBlock, stopLossCovered, behaviouralCovered,
                !behavioural.isEmpty(), List.copyOf(creates), List.copyOf(reactivations));
    }

    private static boolean covered(List<ScopeCheck> scopes, Trigger trigger, BigDecimal amount, Instant now) {
        if (scopes == null) {
            return false;
        }
        for (ScopeCheck scope : scopes) {
            if (scope.scope() != trigger.scope() || scope.subjectId() != trigger.subjectId()) {
                continue;
            }
            OperationalRestriction row = scope.row();
            return row != null
                    && row.usable(now, amount)
                    && AuthorizationCoverage.covers(row.currentReason(), trigger.reason());
        }
        return false;
    }

    private static Trigger match(List<Trigger> triggers, RestrictionScope scope, long subjectId) {
        for (Trigger trigger : triggers) {
            if (trigger.scope() == scope && trigger.subjectId() == subjectId) {
                return trigger;
            }
        }
        return null;
    }
}
