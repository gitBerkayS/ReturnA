package com.returna.oraclepossim.service.exposure;

import com.returna.oraclepossim.service.returns.RefundCalculator;

import java.math.BigDecimal;

public final class ExposureMath {

    private ExposureMath() {
    }

    /**
     * @param settled eligible settled exposure already inside the subject's window
     * @param priorReserved outstanding reservations claimed before this one; later claims are excluded
     * @param current this refund, counted once and not also present in {@code priorReserved}
     */
    public static BigDecimal project(BigDecimal settled, BigDecimal priorReserved, BigDecimal current) {
        return RefundCalculator.money(RefundCalculator.money(settled)
                .add(RefundCalculator.money(priorReserved))
                .add(RefundCalculator.money(current)));
    }

    /** An amount equal to the limit is inside the automatic ceiling. */
    public static boolean exceeds(BigDecimal projected, BigDecimal limit) {
        return RefundCalculator.money(projected).compareTo(RefundCalculator.money(limit)) > 0;
    }
}
