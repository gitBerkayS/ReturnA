package com.returna.oraclepossim.authorization;

import java.math.BigDecimal;

public record ReturnHistorySnapshot(
        int customerCompletedReturnCount90d,
        int customerSameSkuReturnCount,
        int customerPriorRefundCount,
        BigDecimal customerMedianRefund,
        int cashierCompletedReturnsToday
) {
}
