package com.returna.oraclepossim.service.returns;

import jakarta.annotation.PostConstruct;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Eligibility limits for a return that has no verified purchase.
 * These are not behavioural weights and they do not change an exposure ceiling.
 *
 * <p>A blind line is priced from the product's current catalogue price, snapshotted onto the
 * line. That price was not paid on a sale this server can see, so the quantity and the refund
 * are capped here. The customer and employee exposure ceilings still apply on top.
 * One line per product, at most {@code maxLineQuantity} units, at most {@code maxLines} lines,
 * and a refund total at most {@code maxRefund}. A unit whose catalogue price already exceeds
 * {@code maxRefund} cannot be returned without a receipt. The default refund cap is {@code 200.00},
 * the same amount as the existing high-value basket, and it stays below the customer ceiling.
 */
@ConfigurationProperties(prefix = "possim.blind-return")
public class BlindReturnPolicy {

    private BigDecimal maxRefund = new BigDecimal("200.00");
    private BigDecimal maxLineQuantity = new BigDecimal("2");
    private int maxLines = 5;

    @PostConstruct
    public void validate() {
        maxRefund = money(maxRefund, "possim.blind-return.max-refund");
        maxLineQuantity = quantity(maxLineQuantity, "possim.blind-return.max-line-quantity");
        if (maxLines < 1) {
            throw new IllegalStateException("possim.blind-return.max-lines must be at least 1");
        }
    }

    public BigDecimal getMaxRefund() {
        return maxRefund;
    }

    public void setMaxRefund(BigDecimal maxRefund) {
        this.maxRefund = maxRefund;
    }

    public BigDecimal getMaxLineQuantity() {
        return maxLineQuantity;
    }

    public void setMaxLineQuantity(BigDecimal maxLineQuantity) {
        this.maxLineQuantity = maxLineQuantity;
    }

    public int getMaxLines() {
        return maxLines;
    }

    public void setMaxLines(int maxLines) {
        this.maxLines = maxLines;
    }

    private static BigDecimal money(BigDecimal value, String name) {
        if (value == null || value.signum() <= 0) {
            throw new IllegalStateException(name + " must be greater than zero");
        }
        if (value.scale() > 2) {
            throw new IllegalStateException(name + " supports at most 2 decimal places");
        }
        try {
            return value.setScale(2, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException ex) {
            throw new IllegalStateException(name + " supports at most 2 decimal places");
        }
    }

    private static BigDecimal quantity(BigDecimal value, String name) {
        if (value == null || value.signum() <= 0) {
            throw new IllegalStateException(name + " must be greater than zero");
        }
        if (value.scale() > 4) {
            throw new IllegalStateException(name + " supports at most 4 decimal places");
        }
        try {
            return value.setScale(4, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException ex) {
            throw new IllegalStateException(name + " supports at most 4 decimal places");
        }
    }
}
