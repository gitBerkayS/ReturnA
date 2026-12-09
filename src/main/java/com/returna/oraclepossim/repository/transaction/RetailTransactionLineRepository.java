package com.returna.oraclepossim.repository.transaction;

import com.returna.oraclepossim.model.transaction.RetailTransactionLine;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface RetailTransactionLineRepository extends JpaRepository<RetailTransactionLine, Long> {

    List<RetailTransactionLine> findByTransactionId(Long transactionId);

    Optional<RetailTransactionLine> findByIdAndTransactionId(Long id, Long transactionId);

    List<RetailTransactionLine> findByOriginalSaleLineId(Long originalSaleLineId);
}
