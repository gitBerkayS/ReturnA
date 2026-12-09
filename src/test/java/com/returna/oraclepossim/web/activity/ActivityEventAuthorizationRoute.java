package com.returna.oraclepossim.web.activity;

import com.returna.oraclepossim.authorization.AssessmentPayload;
import com.returna.oraclepossim.authorization.AuthorizationDecision;
import com.returna.oraclepossim.authorization.AuthorizationResult;
import com.returna.oraclepossim.authorization.ReturnAuthorizationContext;
import com.returna.oraclepossim.authorization.TenderAuthorizationRoute;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.model.transaction.TransactionStatus;
import com.returna.oraclepossim.model.transaction.TransactionType;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@TestConfiguration
public class ActivityEventAuthorizationRoute {

    @Bean
    TenderAuthorizationRoute scriptedAuthorizationRoute(RetailTransactionRepository transactions) {
        return new TenderAuthorizationRoute() {
            private final Map<Long, Integer> calls = new ConcurrentHashMap<>();

            @Override
            public String name() {
                return "scripted";
            }

            @Override
            public AuthorizationResult authorize(ReturnAuthorizationContext context) {
                String sku = context.lines().get(0).sku();
                int call = calls.merge(context.returnId(), 1, Integer::sum);
                if (sku.contains("DENY")) {
                    return new AuthorizationResult(AuthorizationDecision.DENY, "Denied by test route");
                }
                if (sku.contains("REVIEW")) {
                    return new AuthorizationResult(AuthorizationDecision.MANAGER_REVIEW, "Manager review required");
                }
                if (sku.contains("OUTAGE")) {
                    return new AuthorizationResult(
                            AuthorizationDecision.MANAGER_REVIEW,
                            "held",
                            new AssessmentPayload("unscored", 0, "MEDIUM", List.of(
                                    new AssessmentPayload.Reason("AGENT_UNAVAILABLE", 99, "DO_NOT_COPY_DETAIL"))));
                }
                if (sku.contains("BOOM")) {
                    if (call == 1) {
                        throw new IllegalStateException("card 4111111111111111");
                    }
                    return new AuthorizationResult(AuthorizationDecision.APPROVE, "recovered");
                }
                if (sku.contains("NULLDEC")) {
                    if (call == 1) {
                        return new AuthorizationResult(null, "missing", null);
                    }
                    return new AuthorizationResult(AuthorizationDecision.APPROVE, "recovered");
                }
                if (sku.contains("STALE") && call == 1) {
                    RetailTransaction current = transactions.findById(context.returnId()).orElseThrow();
                    current.setReceiptNumber("changed-" + context.returnId());
                    transactions.saveAndFlush(current);
                }
                if (sku.contains("RACE")) {
                    transactions.findByOriginalTransactionId(context.originalTransactionId()).stream()
                            .filter(transaction -> transaction.getType() == TransactionType.RETURN)
                            .filter(transaction -> !transaction.getId().equals(context.returnId()))
                            .filter(transaction -> transaction.getStatus() != TransactionStatus.COMPLETED)
                            .forEach(transaction -> {
                                transaction.setStatus(TransactionStatus.COMPLETED);
                                transactions.saveAndFlush(transaction);
                            });
                }
                return new AuthorizationResult(AuthorizationDecision.APPROVE, "Approved by test route");
            }
        };
    }
}
