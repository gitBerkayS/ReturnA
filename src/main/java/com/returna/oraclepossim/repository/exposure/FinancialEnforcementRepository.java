package com.returna.oraclepossim.repository.exposure;

import com.returna.oraclepossim.model.exposure.FinancialEnforcement;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface FinancialEnforcementRepository extends JpaRepository<FinancialEnforcement, Long> {

    Optional<FinancialEnforcement> findByReturnTransactionId(Long returnTransactionId);

    List<FinancialEnforcement> findByReturnTransactionIdIn(Collection<Long> returnTransactionIds);
}
