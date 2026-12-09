package com.returna.oraclepossim.authorization.local;

import com.returna.oraclepossim.authorization.AuthorizationDecision;
import com.returna.oraclepossim.authorization.AuthorizationResult;
import com.returna.oraclepossim.authorization.ReturnAuthorizationContext;
import com.returna.oraclepossim.authorization.TenderAuthorizationRoute;
import org.springframework.stereotype.Component;

@Component
public class LocalTenderAuthorizationRoute implements TenderAuthorizationRoute {

    public static final String NAME = "local";

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public AuthorizationResult authorize(ReturnAuthorizationContext context) {
        if (context.lines() == null || context.lines().isEmpty()) {
            return new AuthorizationResult(AuthorizationDecision.DENY, "Return has no items");
        }
        if (context.refundTotal() == null || context.refundTotal().signum() <= 0) {
            return new AuthorizationResult(AuthorizationDecision.DENY, "Refund total must be greater than zero");
        }
        if (context.tenderType() == null || context.tenderType().isBlank()) {
            return new AuthorizationResult(AuthorizationDecision.DENY, "Refund tender is required");
        }
        return new AuthorizationResult(AuthorizationDecision.APPROVE, "Approved by local tender authorization");
    }
}
