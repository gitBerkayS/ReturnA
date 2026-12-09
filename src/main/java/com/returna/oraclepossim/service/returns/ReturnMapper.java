package com.returna.oraclepossim.service.returns;

import com.returna.oraclepossim.authorization.ReturnAuthorizationContext;
import com.returna.oraclepossim.authorization.ReturnLineContext;
import com.returna.oraclepossim.dto.decision.RefundDecisionResponse;
import com.returna.oraclepossim.dto.returns.ReturnItemResponse;
import com.returna.oraclepossim.dto.returns.ReturnResponse;
import com.returna.oraclepossim.dto.returns.TenderResponse;
import com.returna.oraclepossim.dto.review.ManagerReviewResponse;
import com.returna.oraclepossim.dto.risk.AssessmentResponse;
import com.returna.oraclepossim.dto.risk.ReasonResponse;
import com.returna.oraclepossim.model.catalog.ReturnRiskCategory;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.model.transaction.RetailTransactionLine;
import com.returna.oraclepossim.model.transaction.TenderLine;
import com.returna.oraclepossim.repository.review.ManagerReviewRepository;
import com.returna.oraclepossim.repository.risk.RiskAssessmentRepository;
import com.returna.oraclepossim.repository.decision.RefundDecisionRepository;
import com.returna.oraclepossim.service.decision.RefundDecisionMapper;
import com.returna.oraclepossim.service.exposure.EnforcementMapper;
import com.returna.oraclepossim.service.risk.ReturnHistoryAssembler;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

@Component
public class ReturnMapper {

    private final String currency;
    private final ReturnHistoryAssembler history;
    private final RiskAssessmentRepository assessments;
    private final ManagerReviewRepository reviews;
    private final EnforcementMapper enforcement;
    private final RefundDecisionRepository decisions;
    private final RefundDecisionMapper decisionMapper;

    public ReturnMapper(@Value("${possim.currency:CAD}") String currency, ReturnHistoryAssembler history,
                        RiskAssessmentRepository assessments, ManagerReviewRepository reviews,
                        EnforcementMapper enforcement, RefundDecisionRepository decisions,
                        RefundDecisionMapper decisionMapper) {
        this.currency = currency;
        this.history = history;
        this.assessments = assessments;
        this.reviews = reviews;
        this.enforcement = enforcement;
        this.decisions = decisions;
        this.decisionMapper = decisionMapper;
    }

    public String currency() {
        return currency;
    }

    public ReturnItemResponse toItem(RetailTransactionLine line) {
        BigDecimal unitPrice = RefundCalculator.unitPrice(line);
        RetailTransactionLine original = line.getOriginalSaleLine();
        return new ReturnItemResponse(
                line.getId(),
                original == null ? null : original.getId(),
                line.getProduct().getSku(),
                line.getProduct().getDescription(),
                line.getQuantity(),
                RefundCalculator.money(unitPrice),
                RefundCalculator.lineAmount(line.getQuantity(), unitPrice),
                line.getReason(),
                line.getCondition(),
                line.getPriceSource() == null ? null : line.getPriceSource().name());
    }

    public ReturnResponse toResponse(RetailTransaction returnTx) {
        List<ReturnItemResponse> items = returnTx.getLines().stream().map(this::toItem).toList();
        BigDecimal total = items.stream()
                .map(ReturnItemResponse::lineRefundAmount)
                .reduce(RefundCalculator.money(BigDecimal.ZERO), BigDecimal::add);
        TenderResponse tender = null;
        if (!returnTx.getTenderLines().isEmpty()) {
            TenderLine tenderLine = returnTx.getTenderLines().get(0);
            tender = new TenderResponse(
                    tenderLine.getId(),
                    tenderLine.getType(),
                    RefundCalculator.money(tenderLine.getAmount()));
        }
        RetailTransaction sale = returnTx.getOriginalTransaction();
        Long originalId = sale == null ? null : sale.getId();
        Long purchaserId = sale == null || sale.getCustomer() == null ? null : sale.getCustomer().getId();
        Long returningId = returnTx.getReturningCustomer() == null ? null : returnTx.getReturningCustomer().getId();
        return new ReturnResponse(
                returnTx.getId(),
                originalId,
                purchaserId,
                returningId,
                returnTx.getType(),
                returnTx.getStatus(),
                RefundCalculator.money(total),
                currency,
                items,
                tender,
                assessment(returnTx.getId()),
                review(returnTx.getId()),
                enforcement.find(returnTx.getId()),
                decision(returnTx.getId()),
                returnTx.getReturnBasis().name(),
                returnTx.getPurchaseVerification().name());
    }

    public ReturnAuthorizationContext toContext(RetailTransaction returnTx, BigDecimal refundTotal) {
        String tenderType = returnTx.getTenderLines().isEmpty()
                ? null
                : returnTx.getTenderLines().get(0).getType().name();
        List<ReturnLineContext> lines = returnTx.getLines().stream().map(line -> {
            BigDecimal unitPrice = RefundCalculator.unitPrice(line);
            RetailTransactionLine original = line.getOriginalSaleLine();
            ReturnRiskCategory category = line.getProduct().getReturnRiskCategory();
            return new ReturnLineContext(
                    line.getId(),
                    original == null ? null : original.getId(),
                    line.getProduct().getSku(),
                    line.getQuantity(),
                    RefundCalculator.money(unitPrice),
                    RefundCalculator.money(line.getProduct().getCurrentPrice()),
                    RefundCalculator.lineAmount(line.getQuantity(), unitPrice),
                    line.getReason(),
                    line.getCondition(),
                    category == null ? ReturnRiskCategory.NORMAL.name() : category.name());
        }).toList();
        RetailTransaction sale = returnTx.getOriginalTransaction();
        return new ReturnAuthorizationContext(
                returnTx.getId(),
                returnTx.getVersion(),
                sale == null ? null : sale.getId(),
                sale == null ? null : sale.getOccurredAt(),
                returnTx.getOccurredAt(),
                returnTx.getCustomer() == null ? null : returnTx.getCustomer().getId(),
                returnTx.getStoreId(),
                returnTx.getEmployee().getUsername(),
                RefundCalculator.money(refundTotal),
                currency,
                tenderType,
                lines,
                history.snapshot(returnTx));
    }

    private RefundDecisionResponse decision(Long returnId) {
        if (returnId == null) {
            return null;
        }
        return decisions.findByReturnTransactionId(returnId).map(decisionMapper::toResponse).orElse(null);
    }

    private AssessmentResponse assessment(Long returnId) {
        if (returnId == null) {
            return null;
        }
        return assessments.findByReturnTransactionId(returnId)
                .map(found -> new AssessmentResponse(
                        found.getScore(),
                        found.getLevel(),
                        found.getDecision(),
                        found.getPolicyVersion(),
                        found.getReasons().stream()
                                .map(reason -> new ReasonResponse(reason.getCode(), reason.getPoints(), reason.getDetail()))
                                .toList()))
                .orElse(null);
    }

    private ManagerReviewResponse review(Long returnId) {
        if (returnId == null) {
            return null;
        }
        return reviews.findByReturnTransactionId(returnId)
                .map(found -> new ManagerReviewResponse(
                        found.getManager().getUsername(),
                        found.getDecision(),
                        found.getNote(),
                        found.getDecidedAt()))
                .orElse(null);
    }
}
