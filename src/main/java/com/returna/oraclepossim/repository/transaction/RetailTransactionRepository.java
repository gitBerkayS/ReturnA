package com.returna.oraclepossim.repository.transaction;

import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.model.transaction.TransactionType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;
import java.time.LocalDate;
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

    List<RetailTransaction> findByStatus(TransactionStatus status);

    List<RetailTransaction> findByTypeAndStatus(TransactionType type, TransactionStatus status);

    List<RetailTransaction> findByTypeAndStatusOrderByIdAsc(TransactionType type, TransactionStatus status);

    List<RetailTransaction> findByOriginalTransactionId(Long originalTransactionId);

    List<RetailTransaction> findByEmployeeId(Long employeeId);

    List<RetailTransaction> findByCustomerId(Long customerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select transaction from RetailTransaction transaction where transaction.id = :id")
    Optional<RetailTransaction> lockById(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select transaction from RetailTransaction transaction where transaction.id = :id")
    Optional<RetailTransaction> findLockedById(@Param("id") Long id);
}
