package com.returna.oraclepossim.dto.returns;

import com.returna.oraclepossim.dto.decision.RefundDecisionResponse;
import com.returna.oraclepossim.dto.exposure.EnforcementResponse;
import com.returna.oraclepossim.dto.review.ManagerReviewResponse;
import com.returna.oraclepossim.dto.risk.AssessmentResponse;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.model.transaction.TransactionType;

import java.math.BigDecimal;
import java.util.List;

public record ReturnResponse(
        Long returnId,
        Long originalTransactionId,
        Long originalPurchaserId,
        Long returningCustomerId,
        TransactionType type,
        TransactionStatus status,
        BigDecimal refundTotal,
        String currency,
        List<ReturnItemResponse> items,
        TenderResponse tender,
        AssessmentResponse assessment,
        ManagerReviewResponse managerReview,
        EnforcementResponse enforcement,
        RefundDecisionResponse decision,
        String returnBasis,
        String purchaseVerification
) {
}
