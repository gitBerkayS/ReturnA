package com.returna.oraclepossim.service.transaction;

import com.returna.oraclepossim.dto.transaction.TransactionLineResponse;
import com.returna.oraclepossim.dto.transaction.TransactionResponse;
import com.returna.oraclepossim.exception.transaction.MissingReceiptNumberException;
import com.returna.oraclepossim.exception.transaction.TransactionNotEligibleException;
import com.returna.oraclepossim.exception.transaction.TransactionNotFoundException;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.model.transaction.RetailTransactionLine;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.model.transaction.TransactionType;
import com.returna.oraclepossim.repository.transaction.RetailTransactionLineRepository;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional(readOnly = true)
public class TransactionService {

    private final RetailTransactionRepository transactions;
    private final RetailTransactionLineRepository lines;

    public TransactionService(RetailTransactionRepository transactions, RetailTransactionLineRepository lines) {
        this.transactions = transactions;
        this.lines = lines;
    }

    public TransactionResponse getTransactionById(Long id) {
        RetailTransaction transaction = transactions.findById(id)
                .orElseThrow(() -> new TransactionNotFoundException(id));
        if (!isCompletedSale(transaction)) {
            throw new TransactionNotEligibleException(id);
        }
        return toResponse(transaction);
    }

    public List<TransactionResponse> searchByReceiptNumber(String receiptNumber) {
        if (receiptNumber == null || receiptNumber.isBlank()) {
            throw new MissingReceiptNumberException();
        }
        List<RetailTransaction> matches = transactions.findByReceiptNumber(receiptNumber);
        if (matches.isEmpty()) {
            throw new TransactionNotFoundException(receiptNumber);
        }
        List<RetailTransaction> sales = matches.stream()
                .filter(this::isCompletedSale)
                .toList();
        if (sales.isEmpty()) {
            throw new TransactionNotEligibleException(receiptNumber);
        }
        return sales.stream()
                .map(this::toResponse)
                .toList();
    }

    private boolean isCompletedSale(RetailTransaction transaction) {
        return transaction.getType() == TransactionType.SALE
                && transaction.getStatus() == TransactionStatus.COMPLETED;
    }

    private TransactionResponse toResponse(RetailTransaction transaction) {
        List<TransactionLineResponse> items = lines.findByTransactionId(transaction.getId()).stream()
                .map(this::toLine)
                .toList();
        return new TransactionResponse(
                transaction.getId(),
                transaction.getReceiptNumber(),
                transaction.getType(),
                transaction.getStatus(),
                transaction.getStoreId(),
                transaction.getRegisterId(),
                transaction.getBusinessDate(),
                items
        );
    }

    private TransactionLineResponse toLine(RetailTransactionLine line) {
        return new TransactionLineResponse(
                line.getId(),
                line.getProduct().getSku(),
                line.getProduct().getDescription(),
                line.getQuantity(),
                line.getActualUnitPrice()
        );
    }
}
