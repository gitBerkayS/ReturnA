package com.returna.oraclepossim.repository.transaction;

import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.model.transaction.TransactionType;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface RetailTransactionRepository extends JpaRepository<RetailTransaction, Long> {

    List<RetailTransaction> findByReceiptNumber(String receiptNumber);

    boolean existsByReceiptNumber(String receiptNumber);

    List<RetailTransaction> findByReceiptNumberAndTypeAndStatus(
            String receiptNumber, TransactionType type, TransactionStatus status);

    Optional<RetailTransaction> findByIdAndTypeAndStatus(Long id, TransactionType type, TransactionStatus status);

    Optional<RetailTransaction> findByReceiptNumberAndStoreIdAndRegisterIdAndBusinessDate(
            String receiptNumber, String storeId, String registerId, LocalDate businessDate);

    List<RetailTransaction> findByTypeAndStatusOrderByIdAsc(TransactionType type, TransactionStatus status);

    List<RetailTransaction> findByOriginalTransactionId(Long originalTransactionId);

    List<RetailTransaction> findByEmployeeIdIn(Collection<Long> employeeIds);

    List<RetailTransaction> findByCustomerIdAndType(Long customerId, TransactionType type);

    Page<RetailTransaction> findByCustomerId(Long customerId, Pageable pageable);

    List<RetailTransaction> findByEmployeeIdAndType(Long employeeId, TransactionType type);

    @EntityGraph(attributePaths = {"lines", "lines.product"})
    List<RetailTransaction> findByCustomerIdAndTypeAndStatus(
            Long customerId, TransactionType type, TransactionStatus status);

    @EntityGraph(attributePaths = {"lines", "lines.product"})
    List<RetailTransaction> findByCustomerIdAndTypeAndStatusAndIdNot(
            Long customerId, TransactionType type, TransactionStatus status, Long id);

    long countByEmployeeIdAndTypeAndStatusAndOccurredAtGreaterThanEqualAndOccurredAtLessThan(
            Long employeeId, TransactionType type, TransactionStatus status, Instant fromInclusive, Instant toExclusive);

    long countByEmployeeIdAndTypeAndStatusAndOccurredAtGreaterThanEqualAndOccurredAtLessThanAndIdNot(
            Long employeeId, TransactionType type, TransactionStatus status, Instant fromInclusive, Instant toExclusive,
            Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<RetailTransaction> findLockedById(Long id);

    @Query("select c.id from RetailTransaction r left join r.customer c where r.id = :id")
    Long findCustomerId(@Param("id") Long id);

    @Query("select c.id from RetailTransaction r left join r.returningCustomer c where r.id = :id")
    Long findReturningCustomerId(@Param("id") Long id);

    default List<RetailTransaction> findCompletedReturnsForCustomer(Long customerId, Long excludeReturnId) {
        if (excludeReturnId == null) {
            return findByCustomerIdAndTypeAndStatus(customerId, TransactionType.RETURN, TransactionStatus.COMPLETED);
        }
        return findByCustomerIdAndTypeAndStatusAndIdNot(
                customerId, TransactionType.RETURN, TransactionStatus.COMPLETED, excludeReturnId);
    }

    default long countCompletedReturnsForEmployeeBetween(Long employeeId, Instant fromInclusive, Instant toExclusive,
                                                         Long excludeReturnId) {
        if (excludeReturnId == null) {
            return countByEmployeeIdAndTypeAndStatusAndOccurredAtGreaterThanEqualAndOccurredAtLessThan(
                    employeeId, TransactionType.RETURN, TransactionStatus.COMPLETED, fromInclusive, toExclusive);
        }
        return countByEmployeeIdAndTypeAndStatusAndOccurredAtGreaterThanEqualAndOccurredAtLessThanAndIdNot(
                employeeId, TransactionType.RETURN, TransactionStatus.COMPLETED, fromInclusive, toExclusive,
                excludeReturnId);
    }
}
