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
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional(readOnly = true)
public class TransactionService {

    private final RetailTransactionRepository transactions;

    public TransactionService(RetailTransactionRepository transactions) {
        this.transactions = transactions;
    }

    public TransactionResponse getTransactionById(Long id) {
        return transactions.findByIdAndTypeAndStatus(id, TransactionType.SALE, TransactionStatus.COMPLETED)
                .map(this::toResponse)
                .orElseThrow(() -> transactions.existsById(id)
                        ? new TransactionNotEligibleException(id)
                        : new TransactionNotFoundException(id));
    }

    public List<TransactionResponse> searchByReceiptNumber(String receiptNumber) {
        if (receiptNumber == null || receiptNumber.isBlank()) {
            throw new MissingReceiptNumberException();
        }
        if (!transactions.existsByReceiptNumber(receiptNumber)) {
            throw new TransactionNotFoundException(receiptNumber);
        }
        List<RetailTransaction> sales = transactions.findByReceiptNumberAndTypeAndStatus(
                receiptNumber, TransactionType.SALE, TransactionStatus.COMPLETED);
        if (sales.isEmpty()) {
            throw new TransactionNotEligibleException(receiptNumber);
        }
        return sales.stream()
                .map(this::toResponse)
                .toList();
    }

    private TransactionResponse toResponse(RetailTransaction transaction) {
        List<TransactionLineResponse> items = transaction.getLines().stream()
                .map(this::toLine)
                .toList();
        Long customerId = transaction.getCustomer() == null ? null : transaction.getCustomer().getId();
        return new TransactionResponse(
                transaction.getId(),
                transaction.getReceiptNumber(),
                transaction.getType(),
                transaction.getStatus(),
                transaction.getStoreId(),
                transaction.getRegisterId(),
                transaction.getBusinessDate(),
                items,
                customerId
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
