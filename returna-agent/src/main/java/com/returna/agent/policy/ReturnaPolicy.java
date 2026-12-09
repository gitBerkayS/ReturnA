package com.returna.agent.policy;

import com.returna.agent.dto.EvaluationHistory;
import com.returna.agent.dto.EvaluationLine;
import com.returna.agent.dto.EvaluationRequest;
import com.returna.agent.dto.EvaluationResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

@Component
public class ReturnaPolicy {

    public static final String POLICY_VERSION = "returna-policy-v1";

    private static final BigDecimal HIGH_VALUE = new BigDecimal("200");
    private static final Duration SHORT_WINDOW = Duration.ofDays(7);

    private final int cashierVelocityThreshold;

    public ReturnaPolicy(@Value("${returna.policy.cashier-returns-today:5}") int cashierVelocityThreshold) {
        this.cashierVelocityThreshold = cashierVelocityThreshold;
    }

    public EvaluationResponse evaluate(EvaluationRequest request) {
        List<EvaluationLine> lines = request.lines() == null ? List.of() : request.lines();
        EvaluationHistory history = request.history();
        boolean knownCustomer = request.customerId() != null;
        List<EvaluationResponse.Reason> reasons = new ArrayList<>();

        if (request.refundTotal() != null && request.refundTotal().compareTo(HIGH_VALUE) >= 0) {
            reasons.add(reason("HIGH_VALUE", 15, "Refund total is at least 200"));
        }
        if (openedWithinWindow(request, lines)) {
            reasons.add(reason("SHORT_WINDOW_OPENED", 25,
                    "An opened or used item is being returned within 7 days of the sale"));
        }
        if (lines.stream().anyMatch(ReturnaPolicy::damaged)) {
            reasons.add(reason("DAMAGED", 10, "A line is damaged or was returned as damaged"));
        }
        if (lines.stream().anyMatch(line -> "WRONG_ITEM".equals(line.reasonCode()))) {
            reasons.add(reason("WRONG_ITEM", 20, "A line was returned as the wrong item"));
        }
        if (knownCustomer && history != null && history.customerCompletedReturnCount90d() >= 3) {
            reasons.add(reason("FREQUENT_RETURNS", 25,
                    "This customer has 3 or more completed returns in 90 days"));
        }
        if (knownCustomer && history != null && history.customerSameSkuReturnCount() >= 1) {
            reasons.add(reason("REPEAT_SKU", 20, "This customer has already returned one of these items"));
        }
        if (!knownCustomer) {
            reasons.add(reason("NO_CUSTOMER", 10, "The original sale has no customer"));
        }
        if (lines.stream().anyMatch(line -> "HIGH".equals(line.returnRiskCategory()))) {
            reasons.add(reason("HIGH_RISK_CATEGORY", 10, "At least one item is in a high-risk category"));
        }
        if (history != null && history.cashierCompletedReturnsToday() >= cashierVelocityThreshold) {
            reasons.add(reason("CASHIER_VELOCITY", 10,
                    "This cashier has already completed " + cashierVelocityThreshold + " returns today"));
        }
        if (!knownCustomer || history == null || history.customerPriorRefundCount() < 3) {
            reasons.add(reason("INSUFFICIENT_HISTORY", 0,
                    "Fewer than 3 prior completed refunds, so the amount anomaly was not applied"));
        } else if (amountAnomaly(request, history)) {
            reasons.add(reason("AMOUNT_ANOMALY", 15,
                    "Refund is at least twice this customer's median prior refund"));
        }

        int score = Math.min(100, reasons.stream().mapToInt(EvaluationResponse.Reason::points).sum());
        String level;
        String decision;
        if (score >= 80) {
            level = "HIGH";
            decision = "DENY";
        } else if (score >= 40) {
            level = "MEDIUM";
            decision = "MANAGER_REVIEW";
        } else {
            level = "LOW";
            decision = "APPROVE";
        }
        return new EvaluationResponse(
                request.returnId(), request.version(), score, level, decision, POLICY_VERSION, List.copyOf(reasons));
    }

    private static boolean openedWithinWindow(EvaluationRequest request, List<EvaluationLine> lines) {
        if (request.saleOccurredAt() == null || request.returnOccurredAt() == null) {
            return false;
        }
        if (request.returnOccurredAt().isBefore(request.saleOccurredAt())) {
            return false;
        }
        if (Duration.between(request.saleOccurredAt(), request.returnOccurredAt()).compareTo(SHORT_WINDOW) > 0) {
            return false;
        }
        return lines.stream().anyMatch(line -> "OPENED".equals(line.condition()) || "USED".equals(line.condition()));
    }

    private static boolean damaged(EvaluationLine line) {
        return "DAMAGED".equals(line.condition()) || "DAMAGED".equals(line.reasonCode());
    }

    private static boolean amountAnomaly(EvaluationRequest request, EvaluationHistory history) {
        if (request.refundTotal() == null || history.customerMedianRefund() == null) {
            return false;
        }
        return request.refundTotal().compareTo(history.customerMedianRefund().multiply(new BigDecimal("2"))) >= 0;
    }

    private static EvaluationResponse.Reason reason(String code, int points, String detail) {
        return new EvaluationResponse.Reason(code, points, detail);
    }
}
