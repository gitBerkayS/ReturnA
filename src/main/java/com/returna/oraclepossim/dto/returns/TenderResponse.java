package com.returna.oraclepossim.dto.returns;

import com.returna.oraclepossim.model.transaction.TenderType;

import java.math.BigDecimal;

public record TenderResponse(Long tenderId, TenderType tenderType, BigDecimal amount) {
}
