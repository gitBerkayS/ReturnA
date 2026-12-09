package com.returna.oraclepossim.service.restriction;

import com.returna.oraclepossim.dto.restriction.RestrictionStatusResponse;
import com.returna.oraclepossim.model.restriction.OperationalRestriction;

import java.time.Instant;

/** Manager-facing view of one scope. Scores, exposure, and evidence JSON are not copied. */
final class RestrictionViews {

    private RestrictionViews() {
    }

    static RestrictionStatusResponse clear(String scope, long subjectId) {
        return new RestrictionStatusResponse(
                false, null, scope, subjectId, null, null, false, true, null, null,
                null, true, null, null, null, null, null, null, null, null);
    }

    static RestrictionStatusResponse of(OperationalRestriction row, Instant now) {
        boolean canProceed = row.usable(now, null);
        String authorizedBy = row.getAuthorizedBy() == null ? null : row.getAuthorizedBy().getUsername();
        return new RestrictionStatusResponse(
                !canProceed,
                row.getId(),
                row.getScopeType().name(),
                row.getSubjectId(),
                row.getState().name(),
                row.currentReason(),
                !canProceed,
                canProceed,
                row.getRestrictionPolicyVersion(),
                row.getCreatedAt(),
                row.getCycle(),
                canProceed,
                row.getAuthorizationDecision(),
                row.getAuthorizedAmount(),
                row.getRemainingAmount(),
                row.getAuthorizedAt(),
                row.getExpiresAt(),
                authorizedBy,
                row.getJustification(),
                row.getActionSequence());
    }
}
