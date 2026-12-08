package com.returna.oraclepossim.repository;

import com.returna.oraclepossim.model.RetailTransaction;
import com.returna.oraclepossim.model.TransactionStatus;
import com.returna.oraclepossim.model.TransactionType;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface RetailTransactionRepository extends JpaRepository<RetailTransaction, Long> {

    List<RetailTransaction> findByReceiptNumber(String receiptNumber);

    Optional<RetailTransaction> findByReceiptNumberAndStoreIdAndRegisterIdAndBusinessDate(
            String receiptNumber, String storeId, String registerId, LocalDate businessDate);

    List<RetailTransaction> findByStatus(TransactionStatus status);

    List<RetailTransaction> findByTypeAndStatus(TransactionType type, TransactionStatus status);

    List<RetailTransaction> findByOriginalTransactionId(Long originalTransactionId);

    List<RetailTransaction> findByEmployeeId(Long employeeId);

    List<RetailTransaction> findByCustomerId(Long customerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select transaction from RetailTransaction transaction where transaction.id = :id")
    Optional<RetailTransaction> lockById(@Param("id") Long id);
}
