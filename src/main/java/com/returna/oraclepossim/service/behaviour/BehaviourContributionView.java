package com.returna.oraclepossim.service.behaviour;

import java.time.Instant;

public record BehaviourContributionView(
        String scope,
        String anomalyId,
        String family,
        Long sourceReturnId,
        String activityEventIds,
        int occurrenceIndex,
        int basePoints,
        int repetitionPoints,
        int interventionPoints,
        int awardedPoints,
        int includedPoints,
        int occurrenceCap,
        int familyCap,
        Instant windowStart,
        Instant windowEnd,
        boolean windowEndInclusive,
        String detail
) {
}
