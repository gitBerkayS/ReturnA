package com.returna.oraclepossim.service.returns;

import com.returna.oraclepossim.authorization.ReturnAuthorizationContext;
import com.returna.oraclepossim.authorization.ReturnLineContext;
import com.returna.oraclepossim.dto.returns.ReturnItemResponse;
import com.returna.oraclepossim.dto.returns.ReturnResponse;
import com.returna.oraclepossim.dto.returns.TenderResponse;
import com.returna.oraclepossim.dto.review.ManagerReviewResponse;
import com.returna.oraclepossim.repository.review.ManagerReviewRepository;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.model.transaction.RetailTransactionLine;
import com.returna.oraclepossim.model.transaction.TenderLine;
import com.returna.oraclepossim.service.exposure.EnforcementMapper;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

@Component
public class ReturnMapper {

    private final String currency;
    private final ManagerReviewRepository reviews;
    private final EnforcementMapper enforcement;

    public ReturnMapper(@Value("${possim.currency:CAD}") String currency, ManagerReviewRepository reviews,
                        EnforcementMapper enforcement) {
        this.currency = currency;
        this.reviews = reviews;
        this.enforcement = enforcement;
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
                line.getCondition());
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
        Long originalId = returnTx.getOriginalTransaction() == null
                ? null
                : returnTx.getOriginalTransaction().getId();
        return new ReturnResponse(
                returnTx.getId(),
                originalId,
                returnTx.getType(),
                returnTx.getStatus(),
                RefundCalculator.money(total),
                currency,
                items,
                tender,
                managerReview(returnTx.getId()),
                enforcement.find(returnTx.getId()));
    }

    private ManagerReviewResponse managerReview(Long returnId) {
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

    public ReturnAuthorizationContext toContext(RetailTransaction returnTx, BigDecimal refundTotal) {
        String tenderType = returnTx.getTenderLines().isEmpty()
                ? null
                : returnTx.getTenderLines().get(0).getType().name();
        List<ReturnLineContext> lines = returnTx.getLines().stream().map(line -> {
            BigDecimal unitPrice = RefundCalculator.unitPrice(line);
            RetailTransactionLine original = line.getOriginalSaleLine();
            return new ReturnLineContext(
                    line.getId(),
                    original == null ? null : original.getId(),
                    line.getProduct().getSku(),
                    line.getQuantity(),
                    RefundCalculator.money(unitPrice),
                    RefundCalculator.lineAmount(line.getQuantity(), unitPrice),
                    line.getReason(),
                    line.getCondition());
        }).toList();
        return new ReturnAuthorizationContext(
                returnTx.getId(),
                returnTx.getVersion(),
                returnTx.getOriginalTransaction() == null ? null : returnTx.getOriginalTransaction().getId(),
                returnTx.getEmployee().getUsername(),
                RefundCalculator.money(refundTotal),
                currency,
                tenderType,
                lines);
    }
}
