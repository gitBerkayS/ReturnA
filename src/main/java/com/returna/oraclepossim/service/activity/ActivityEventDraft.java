package com.returna.oraclepossim.service.activity;

import com.returna.oraclepossim.model.activity.ActivityEventType;
import com.returna.oraclepossim.model.activity.ActivityOutcome;
import com.returna.oraclepossim.model.identity.Employee;
import com.returna.oraclepossim.model.transaction.RetailTransaction;

import java.math.BigDecimal;

public record ActivityEventDraft(
        ActivityEventType type,
        Employee actor,
        RetailTransaction returnTransaction,
        BigDecimal amount,
        ActivityOutcome outcome,
        String correlationId,
        String dedupKey,
        String evidence
) {
}
