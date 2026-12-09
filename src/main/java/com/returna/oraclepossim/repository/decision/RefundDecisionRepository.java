package com.returna.oraclepossim.repository.decision;

import com.returna.oraclepossim.model.decision.RefundDecision;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface RefundDecisionRepository extends JpaRepository<RefundDecision, Long> {

    Optional<RefundDecision> findByReturnTransactionId(Long returnTransactionId);
}
