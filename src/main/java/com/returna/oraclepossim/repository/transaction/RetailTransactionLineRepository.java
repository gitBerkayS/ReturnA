package com.returna.oraclepossim.repository.transaction;

import com.returna.oraclepossim.model.transaction.RetailTransactionLine;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.model.transaction.TransactionType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

public interface RetailTransactionLineRepository extends JpaRepository<RetailTransactionLine, Long> {

    Optional<RetailTransactionLine> findByIdAndTransactionId(Long id, Long transactionId);

    @Query(
            value = """
                    select l from RetailTransactionLine l
                    join l.transaction t
                    join l.product p
                    where t.customer.id = :customerId
                      and t.type = com.returna.oraclepossim.model.transaction.TransactionType.SALE
                      and t.status = com.returna.oraclepossim.model.transaction.TransactionStatus.COMPLETED
                      and (:sku = '' or p.sku = :sku)
                    """,
            countQuery = """
                    select count(l) from RetailTransactionLine l
                    join l.transaction t
                    join l.product p
                    where t.customer.id = :customerId
                      and t.type = com.returna.oraclepossim.model.transaction.TransactionType.SALE
                      and t.status = com.returna.oraclepossim.model.transaction.TransactionStatus.COMPLETED
                      and (:sku = '' or p.sku = :sku)
                    """
    )
    Page<RetailTransactionLine> findCompletedSaleLines(@Param("customerId") Long customerId,
                                                       @Param("sku") String sku,
                                                       Pageable pageable);

    @Query("""
            select l from RetailTransactionLine l
            join fetch l.transaction t
            where l.originalSaleLine.id = :saleLineId
              and t.type = com.returna.oraclepossim.model.transaction.TransactionType.RETURN
            """)
    List<RetailTransactionLine> findReturnLinesForSaleLine(@Param("saleLineId") Long saleLineId);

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
