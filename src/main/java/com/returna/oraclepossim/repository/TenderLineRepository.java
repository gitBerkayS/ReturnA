package com.returna.oraclepossim.repository;

import com.returna.oraclepossim.model.TenderLine;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TenderLineRepository extends JpaRepository<TenderLine, Long> {

    List<TenderLine> findByTransactionId(Long transactionId);
}
