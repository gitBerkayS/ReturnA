package com.returna.oraclepossim.repository.risk;

import com.returna.oraclepossim.model.risk.RiskAssessment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface RiskAssessmentRepository extends JpaRepository<RiskAssessment, Long> {

    Optional<RiskAssessment> findByReturnTransactionId(Long returnTransactionId);

    List<RiskAssessment> findByReturnTransactionIdIn(Collection<Long> returnTransactionIds);
}
