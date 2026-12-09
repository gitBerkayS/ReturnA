package com.returna.oraclepossim.service.returns;

import com.returna.oraclepossim.authorization.AuthorizationResult;
import com.returna.oraclepossim.authorization.TenderAuthorizationRouter;
import com.returna.oraclepossim.dto.returns.ReturnResponse;
import com.returna.oraclepossim.dto.returns.SelectTenderRequest;
import com.returna.oraclepossim.exception.RequestValidationException;
import com.returna.oraclepossim.exception.returns.ReturnCompletionException;
import com.returna.oraclepossim.exception.returns.ReturnNotEditableException;
import com.returna.oraclepossim.exception.returns.ReturnNotFoundException;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.model.transaction.TenderLine;
import com.returna.oraclepossim.model.transaction.TenderType;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.model.transaction.TransactionType;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.repository.transaction.TenderLineRepository;
import com.returna.oraclepossim.service.identity.CurrentEmployee;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Service
public class TenderService {

    private final RetailTransactionRepository transactions;
    private final TenderLineRepository tenders;
    private final ReturnService returns;
    private final CurrentEmployee currentEmployee;
    private final ReturnMapper mapper;
    private final TenderAuthorizationRouter authorization;

    public TenderService(RetailTransactionRepository transactions, TenderLineRepository tenders,
                         ReturnService returns, CurrentEmployee currentEmployee, ReturnMapper mapper,
                         TenderAuthorizationRouter authorization) {
        this.transactions = transactions;
        this.tenders = tenders;
        this.returns = returns;
        this.currentEmployee = currentEmployee;
        this.mapper = mapper;
        this.authorization = authorization;
    }

    @Transactional
    public ReturnResponse selectTender(Long returnId, SelectTenderRequest request) {
        currentEmployee.require();
        if (request != null && request.amount() != null) {
            throw new RequestValidationException(
                    "Refund amounts are calculated from the original purchase price and cannot be submitted by the client");
        }
        if (request == null || request.tenderType() == null) {
            throw new RequestValidationException("Tender type is required");
        }
        RetailTransaction returnTx = requireReturn(returnId);
        if (!ReturnStatePolicy.canSelectTender(returnTx.getStatus())) {
            throw new ReturnNotEditableException("Add items before selecting a refund tender");
        }
        if (returnTx.getLines().isEmpty()) {
            throw new ReturnCompletionException("Return has no items");
        }
        BigDecimal total = RefundCalculator.total(returnTx.getLines());
        if (total.signum() <= 0) {
            throw new RequestValidationException("Refund total must be greater than zero");
        }
        replaceTender(returnTx, request.tenderType(), total);
        return mapper.toResponse(transactions.save(returnTx));
    }

    @Transactional
    public ReturnResponse complete(Long returnId) {
        currentEmployee.require();
        RetailTransaction returnTx = requireReturn(returnId);
        if (returnTx.getOriginalTransaction() == null) {
            throw new ReturnCompletionException("Return is not linked to an original sale");
        }
        Long originalId = returnTx.getOriginalTransaction().getId();
        transactions.lockById(originalId).orElseThrow(() -> new ReturnNotFoundException(returnId));
        returnTx = transactions.lockById(returnId).orElseThrow(() -> new ReturnNotFoundException(returnId));

        if (returnTx.getStatus() == TransactionStatus.COMPLETED) {
            throw new ReturnCompletionException("Return is already completed");
        }
        if (returnTx.getStatus() == TransactionStatus.DENIED) {
            throw new ReturnCompletionException("A denied return cannot be completed");
        }
        if (returnTx.getStatus() == TransactionStatus.PENDING_MANAGER) {
            throw new ReturnCompletionException("Return is waiting for manager review");
        }
        if (returnTx.getStatus() == TransactionStatus.CANCELLED) {
            throw new ReturnCompletionException("A cancelled return cannot be completed");
        }
        if (!ReturnStatePolicy.canComplete(returnTx.getStatus())) {
            throw new ReturnCompletionException("Return is not ready to complete");
        }
        if (returnTx.getLines().isEmpty()) {
            throw new ReturnCompletionException("Return has no items");
        }
        if (returnTx.getTenderLines().isEmpty()) {
            throw new ReturnCompletionException("Select a refund tender before completing the return");
        }

        returns.assertQuantitiesStillReturnable(returnTx);
        BigDecimal total = RefundCalculator.total(returnTx.getLines());
        if (total.signum() <= 0) {
            throw new RequestValidationException("Refund total must be greater than zero");
        }
        replaceTender(returnTx, returnTx.getTenderLines().get(0).getType(), total);

        returnTx.setStatus(TransactionStatus.PENDING_AUTHORIZATION);
        AuthorizationResult result = authorization.authorize(mapper.toContext(returnTx, total));
        applyDecision(returnTx, result, total);
        return mapper.toResponse(transactions.save(returnTx));
    }

    private void applyDecision(RetailTransaction returnTx, AuthorizationResult result, BigDecimal total) {
        if (result == null || result.decision() == null) {
            throw new ReturnCompletionException("Tender authorization did not return a decision");
        }
        switch (result.decision()) {
            case APPROVE -> {
                returnTx.getTenderLines().get(0).setAmount(total);
                returnTx.setStatus(TransactionStatus.COMPLETED);
            }
            case DENY -> returnTx.setStatus(TransactionStatus.DENIED);
            case MANAGER_REVIEW -> returnTx.setStatus(TransactionStatus.PENDING_MANAGER);
            default -> throw new ReturnCompletionException("Unsupported authorization decision");
        }
    }

    private void replaceTender(RetailTransaction returnTx, TenderType tenderType, BigDecimal total) {
        if (!returnTx.getTenderLines().isEmpty()) {
            TenderLine tender = returnTx.getTenderLines().get(0);
            tender.setType(tenderType);
            tender.setAmount(total);
            List<TenderLine> extras = new ArrayList<>(returnTx.getTenderLines()).subList(1, returnTx.getTenderLines().size());
            for (TenderLine extra : new ArrayList<>(extras)) {
                returnTx.getTenderLines().remove(extra);
                tenders.delete(extra);
            }
            return;
        }
        TenderLine tender = new TenderLine(tenderType, total);
        tender.setTransaction(returnTx);
        tenders.save(tender);
        returnTx.getTenderLines().add(tender);
    }

    private RetailTransaction requireReturn(Long returnId) {
        RetailTransaction returnTx = transactions.findById(returnId)
                .orElseThrow(() -> new ReturnNotFoundException(returnId));
        if (returnTx.getType() != TransactionType.RETURN) {
            throw new ReturnNotFoundException(returnId);
        }
        return returnTx;
    }
}
