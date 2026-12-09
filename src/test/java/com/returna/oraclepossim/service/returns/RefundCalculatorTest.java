package com.returna.oraclepossim.service.returns;

import com.returna.oraclepossim.exception.RequestValidationException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RefundCalculatorTest {

    @Test
    void usesActualPurchasePriceAndQuantity() {
        assertEquals(0, RefundCalculator.lineAmount(new BigDecimal("1"), new BigDecimal("299.99"))
                .compareTo(new BigDecimal("299.99")));
        assertEquals(0, RefundCalculator.lineAmount(new BigDecimal("2"), new BigDecimal("199.99"))
                .compareTo(new BigDecimal("399.98")));
        assertEquals(0, RefundCalculator.lineAmount(new BigDecimal("3"), new BigDecimal("12.50"))
                .compareTo(new BigDecimal("37.50")));
    }

    @Test
    void rejectsNonPositiveQuantityAndNegativePrice() {
        assertThrows(RequestValidationException.class,
                () -> RefundCalculator.lineAmount(BigDecimal.ZERO, new BigDecimal("10.00")));
        assertThrows(RequestValidationException.class,
                () -> RefundCalculator.lineAmount(new BigDecimal("-1"), new BigDecimal("10.00")));
        assertThrows(RequestValidationException.class,
                () -> RefundCalculator.lineAmount(BigDecimal.ONE, new BigDecimal("-0.01")));
    }
}
