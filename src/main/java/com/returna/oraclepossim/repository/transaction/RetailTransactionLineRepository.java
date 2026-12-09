package com.returna.oraclepossim.repository.transaction;

import com.returna.oraclepossim.model.transaction.RetailTransactionLine;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.model.transaction.TransactionType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

public interface RetailTransactionLineRepository extends JpaRepository<RetailTransactionLine, Long> {

    Optional<RetailTransactionLine> findByIdAndTransactionId(Long id, Long transactionId);

    List<RetailTransactionLine> findByOriginalSaleLineIdAndTransactionId(Long originalSaleLineId, Long transactionId);

    List<RetailTransactionLine> findByOriginalSaleLineIdAndTransactionTypeAndTransactionStatus(
            Long originalSaleLineId, TransactionType type, TransactionStatus status);

    List<RetailTransactionLine> findByOriginalSaleLineIdAndTransactionTypeAndTransactionStatusAndTransactionIdNot(
            Long originalSaleLineId, TransactionType type, TransactionStatus status, Long transactionId);

    default BigDecimal sumAppliedQuantity(Long originalSaleLineId, Long currentReturnId, Long excludeLineId) {
        BigDecimal onThisReturn = currentReturnId == null
                ? BigDecimal.ZERO
                : totalQuantity(findByOriginalSaleLineIdAndTransactionId(originalSaleLineId, currentReturnId),
                        excludeLineId);
        List<RetailTransactionLine> completed = currentReturnId == null
                ? findByOriginalSaleLineIdAndTransactionTypeAndTransactionStatus(
                        originalSaleLineId, TransactionType.RETURN, TransactionStatus.COMPLETED)
                : findByOriginalSaleLineIdAndTransactionTypeAndTransactionStatusAndTransactionIdNot(
                        originalSaleLineId, TransactionType.RETURN, TransactionStatus.COMPLETED, currentReturnId);
        return onThisReturn.add(totalQuantity(completed, excludeLineId));
    }

    private static BigDecimal totalQuantity(List<RetailTransactionLine> lines, Long excludeLineId) {
        return lines.stream()
                .filter(line -> excludeLineId == null || !excludeLineId.equals(line.getId()))
                .map(RetailTransactionLine::getQuantity)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
