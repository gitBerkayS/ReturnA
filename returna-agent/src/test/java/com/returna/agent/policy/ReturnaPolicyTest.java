package com.returna.agent.policy;

import com.returna.agent.dto.EvaluationHistory;
import com.returna.agent.dto.EvaluationLine;
import com.returna.agent.dto.EvaluationRequest;
import com.returna.agent.dto.EvaluationResponse;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReturnaPolicyTest {

    private final ReturnaPolicy policy = new ReturnaPolicy(5);
    private final Instant now = Instant.parse("2026-12-07T18:00:00Z");

    @Test
    void ordinaryReturnApprovesAndEchoesCorrelation() {
        EvaluationResponse response = policy.evaluate(request(
                12.50, now.minus(30, ChronoUnit.DAYS), now, 7L,
                line("BOTTLE-003", "CHANGED_MIND", "NEW", "NORMAL", "12.50"),
                history(0, 0, 0, null, 0)));

        assertEquals(11L, response.returnId());
        assertEquals(4L, response.version());
        assertEquals(0, response.score());
        assertEquals("LOW", response.level());
        assertEquals("APPROVE", response.decision());
        assertEquals(ReturnaPolicy.POLICY_VERSION, response.policyVersion());
        assertTrue(codes(response).contains("INSUFFICIENT_HISTORY"));
    }

    @Test
    void openedHighValueHeadphonesAreHeld() {
        EvaluationResponse response = policy.evaluate(request(
                299.99, now.minus(2, ChronoUnit.DAYS), now, 7L,
                line("SONY-001", "DEFECTIVE", "OPENED", "HIGH", "299.99"),
                history(0, 0, 0, null, 0)));

        assertEquals(50, response.score());
        assertEquals("MEDIUM", response.level());
        assertEquals("MANAGER_REVIEW", response.decision());
        assertTrue(codes(response).containsAll(List.of(
                "HIGH_VALUE", "SHORT_WINDOW_OPENED", "HIGH_RISK_CATEGORY", "INSUFFICIENT_HISTORY")));
    }

    @Test
    void stackedSignalsDenyAndCapAt100() {
        EvaluationResponse response = policy.evaluate(request(
                250.00, now.minus(1, ChronoUnit.DAYS), now, 7L,
                List.of(
                        line("SONY-001", "WRONG_ITEM", "OPENED", "HIGH", "200.00"),
                        line("JACKET-004", "DAMAGED", "DAMAGED", "HIGH", "50.00")),
                history(3, 1, 3, new BigDecimal("10000.00"), 5)));

        assertEquals(100, response.score());
        assertEquals("HIGH", response.level());
        assertEquals("DENY", response.decision());
        assertTrue(codes(response).containsAll(List.of(
                "HIGH_VALUE", "SHORT_WINDOW_OPENED", "DAMAGED", "WRONG_ITEM",
                "FREQUENT_RETURNS", "REPEAT_SKU", "HIGH_RISK_CATEGORY", "CASHIER_VELOCITY")));
        assertFalse(codes(response).contains("INSUFFICIENT_HISTORY"));
        assertFalse(codes(response).contains("AMOUNT_ANOMALY"));
    }

    @Test
    void coldStartDoesNotTreatALargeRefundAsAnAmountAnomaly() {
        EvaluationResponse response = policy.evaluate(request(
                10.00, now.minus(30, ChronoUnit.DAYS), now, 7L,
                line("BOTTLE-003", "CHANGED_MIND", "NEW", "NORMAL", "10.00"),
                history(2, 0, 2, new BigDecimal("1.00"), 0)));

        assertEquals(0, response.score());
        assertEquals("APPROVE", response.decision());
        assertTrue(codes(response).contains("INSUFFICIENT_HISTORY"));
        assertFalse(codes(response).contains("AMOUNT_ANOMALY"));
    }

    @Test
    void amountAnomalyAppliesOnceHistoryIsDeepEnough() {
        EvaluationResponse response = policy.evaluate(request(
                40.00, now.minus(30, ChronoUnit.DAYS), now, 7L,
                line("BOTTLE-003", "CHANGED_MIND", "NEW", "NORMAL", "40.00"),
                history(0, 0, 3, new BigDecimal("20.00"), 0)));

        assertEquals(15, response.score());
        assertEquals("APPROVE", response.decision());
        assertTrue(codes(response).contains("AMOUNT_ANOMALY"));
        assertFalse(codes(response).contains("INSUFFICIENT_HISTORY"));
    }

    @Test
    void cashierVelocityUsesTheConfiguredThreshold() {
        EvaluationResponse below = policy.evaluate(request(
                10.00, now.minus(30, ChronoUnit.DAYS), now, 7L,
                line("BOTTLE-003", "CHANGED_MIND", "NEW", "NORMAL", "10.00"),
                history(0, 0, 0, null, 4)));
        EvaluationResponse atThreshold = policy.evaluate(request(
                10.00, now.minus(30, ChronoUnit.DAYS), now, 7L,
                line("BOTTLE-003", "CHANGED_MIND", "NEW", "NORMAL", "10.00"),
                history(0, 0, 0, null, 5)));

        assertFalse(codes(below).contains("CASHIER_VELOCITY"));
        assertTrue(codes(atThreshold).contains("CASHIER_VELOCITY"));
        assertEquals(10, atThreshold.score());
    }

    private EvaluationRequest request(double refund, Instant saleAt, Instant returnAt, Long customerId,
                                      EvaluationLine line, EvaluationHistory history) {
        return request(refund, saleAt, returnAt, customerId, List.of(line), history);
    }

    private EvaluationRequest request(double refund, Instant saleAt, Instant returnAt, Long customerId,
                                      List<EvaluationLine> lines, EvaluationHistory history) {
        return new EvaluationRequest(
                11L, 4L, 3L, saleAt, returnAt, customerId, "001", "cashier",
                BigDecimal.valueOf(refund), "CAD", "CASH", lines, history);
    }

    private static EvaluationLine line(String sku, String reason, String condition, String category, String price) {
        BigDecimal amount = new BigDecimal(price);
        return new EvaluationLine(1L, 2L, sku, BigDecimal.ONE, amount, amount, amount, reason, condition, category);
    }

    private static EvaluationHistory history(int recent, int sameSku, int prior, BigDecimal median, int cashierToday) {
        return new EvaluationHistory(recent, sameSku, prior, median, cashierToday);
    }

    private static List<String> codes(EvaluationResponse response) {
        return response.reasons().stream().map(EvaluationResponse.Reason::code).toList();
    }
}
