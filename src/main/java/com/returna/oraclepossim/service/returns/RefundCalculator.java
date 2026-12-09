package com.returna.oraclepossim.service.returns;

import com.returna.oraclepossim.exception.RequestValidationException;
import com.returna.oraclepossim.model.transaction.RetailTransactionLine;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;

public final class RefundCalculator {

    private RefundCalculator() {
    }

    public static BigDecimal money(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_UP);
    }

    public static BigDecimal lineAmount(BigDecimal quantity, BigDecimal actualUnitPrice) {
        if (quantity == null || actualUnitPrice == null) {
            throw new RequestValidationException("Refund price and quantity are required");
        }
        if (quantity.signum() <= 0) {
            throw new RequestValidationException("Return quantity must be greater than zero");
        }
        if (actualUnitPrice.signum() < 0) {
            throw new RequestValidationException("Refund unit price cannot be negative");
        }
        return money(quantity.multiply(actualUnitPrice));
    }

    public static BigDecimal unitPrice(RetailTransactionLine returnLine) {
        RetailTransactionLine original = returnLine.getOriginalSaleLine();
        if (original != null && original.getActualUnitPrice() != null) {
            return original.getActualUnitPrice();
        }
        return returnLine.getActualUnitPrice();
    }

    public static BigDecimal total(Collection<RetailTransactionLine> returnLines) {
        BigDecimal sum = money(BigDecimal.ZERO);
        for (RetailTransactionLine line : returnLines) {
            sum = sum.add(lineAmount(line.getQuantity(), unitPrice(line)));
        }
        return money(sum);
    }
}
