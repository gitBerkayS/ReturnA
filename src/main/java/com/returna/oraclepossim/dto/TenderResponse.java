package com.returna.oraclepossim.dto;

import com.returna.oraclepossim.model.TenderType;

import java.math.BigDecimal;

public record TenderResponse(Long tenderId, TenderType tenderType, BigDecimal amount) {
}
