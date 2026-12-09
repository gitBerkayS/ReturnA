package com.returna.oraclepossim.service.exposure;

import com.returna.oraclepossim.dto.exposure.EnforcementResponse;
import com.returna.oraclepossim.model.exposure.FinancialEnforcement;
import com.returna.oraclepossim.repository.exposure.FinancialEnforcementRepository;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Component
public class EnforcementMapper {

    private final FinancialEnforcementRepository enforcements;

    public EnforcementMapper(FinancialEnforcementRepository enforcements) {
        this.enforcements = enforcements;
    }

    public EnforcementResponse find(Long returnId) {
        if (returnId == null) {
            return null;
        }
        return enforcements.findByReturnTransactionId(returnId).map(this::toResponse).orElse(null);
    }

    public EnforcementResponse toResponse(FinancialEnforcement row) {
        List<EnforcementResponse.Scope> scopes = new ArrayList<>(2);
        if (row.getCustomerId() != null) {
            scopes.add(scope("CUSTOMER", row.getCustomerId(), row.getCustomerExposure(), row.getCustomerLimit(),
                    row.getCurrency(), Boolean.TRUE.equals(row.getCustomerExceeded()),
                    row.getCustomerWindowStart(), row.getCustomerWindowEnd(),
                    Boolean.TRUE.equals(row.getCustomerWindowEndInclusive())));
        }
        scopes.add(scope("EMPLOYEE", row.getEmployeeId(), row.getEmployeeExposure(), row.getEmployeeLimit(),
                row.getCurrency(), row.isEmployeeExceeded(),
                row.getEmployeeWindowStart(), row.getEmployeeWindowEnd(), row.isEmployeeWindowEndInclusive()));
        return new EnforcementResponse(
                row.getCode(),
                row.getPolicyVersion(),
                row.getEvaluatedAt(),
                row.getCurrency(),
                row.getAmount(),
                false,
                List.copyOf(scopes));
    }

    private static EnforcementResponse.Scope scope(String type, Long id, BigDecimal exposure,
                                                   BigDecimal limit, String currency, boolean exceeded,
                                                   Instant windowStart, Instant windowEnd,
                                                   boolean windowEndInclusive) {
        return new EnforcementResponse.Scope(
                type, id.toString(), exposure, limit, currency, exceeded, windowStart, windowEnd, windowEndInclusive);
    }
}
