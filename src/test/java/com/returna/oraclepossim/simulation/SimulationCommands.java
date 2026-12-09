package com.returna.oraclepossim.simulation;

import com.returna.oraclepossim.model.restriction.RestrictionScope;
import com.returna.oraclepossim.model.transaction.TenderType;
import com.returna.oraclepossim.service.returns.RefundCalculator;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

enum RouteOverride {
    DEFAULT,
    AGENT_UNAVAILABLE
}

enum ManagerAction {
    APPROVE,
    DENY
}

enum When {
    ALWAYS,
    IF_HELD,
    IF_PRESENT
}

record ReturnStep(
        Instant at,
        Long customerId,
        long employeeId,
        long saleId,
        int quantity,
        int stock,
        BigDecimal amount,
        String sku,
        TenderType saleTender,
        TenderType refundTender,
        boolean openedOrUsed,
        boolean damaged,
        boolean wrongItem,
        boolean highRisk,
        Instant saleAt,
        Instant returnAt,
        GroundTruth role,
        RouteOverride route,
        boolean reserveOnly
) implements Command {

    static Builder at(Instant at) {
        return new Builder(at);
    }

    static final class Builder {
        private final Instant at;
        private Long customerId;
        private Long employeeId;
        private Long saleId;
        private int quantity = 1;
        private int stock = 1;
        private BigDecimal amount;
        private String sku;
        private TenderType saleTender = TenderType.CASH;
        private TenderType refundTender = TenderType.CASH;
        private boolean openedOrUsed;
        private boolean damaged;
        private boolean wrongItem;
        private boolean highRisk;
        private Instant saleAt;
        private Instant returnAt;
        private GroundTruth role;
        private RouteOverride route = RouteOverride.DEFAULT;
        private boolean reserveOnly;

        private Builder(Instant at) {
            this.at = at;
        }

        Builder customer(Long customerId) {
            this.customerId = customerId;
            return this;
        }

        Builder employee(long employeeId) {
            this.employeeId = employeeId;
            return this;
        }

        Builder sale(long saleId) {
            this.saleId = saleId;
            return this;
        }

        Builder quantity(int quantity) {
            this.quantity = quantity;
            return this;
        }

        Builder stock(int stock) {
            this.stock = stock;
            return this;
        }

        Builder amount(String amount) {
            this.amount = RefundCalculator.money(new BigDecimal(amount));
            return this;
        }

        Builder sku(String sku) {
            this.sku = sku;
            return this;
        }

        Builder tenders(TenderType saleTender, TenderType refundTender) {
            this.saleTender = saleTender;
            this.refundTender = refundTender;
            return this;
        }

        Builder opened() {
            this.openedOrUsed = true;
            return this;
        }

        Builder damaged() {
            this.damaged = true;
            return this;
        }

        Builder wrong() {
            this.wrongItem = true;
            return this;
        }

        Builder highRisk() {
            this.highRisk = true;
            return this;
        }

        Builder saleAt(Instant saleAt) {
            this.saleAt = saleAt;
            return this;
        }

        Builder role(GroundTruth role) {
            this.role = role;
            return this;
        }

        Builder route(RouteOverride route) {
            this.route = route;
            return this;
        }

        Builder reserveOnly() {
            this.reserveOnly = true;
            return this;
        }

        ReturnStep build() {
            if (at == null || employeeId == null || saleId == null || amount == null || sku == null || role == null) {
                throw new IllegalArgumentException("return step is incomplete");
            }
            Instant sold = saleAt == null ? at.minus(30, ChronoUnit.DAYS) : saleAt;
            Instant openedAt = returnAt == null ? at : returnAt;
            return new ReturnStep(at, customerId, employeeId, saleId, quantity, stock, amount, sku,
                    saleTender, refundTender, openedOrUsed, damaged, wrongItem, highRisk, sold, openedAt,
                    role, route, reserveOnly);
        }
    }
}

record ReplayStep(Instant at) implements Command {
}

record RecoverStep(Instant at) implements Command {
}

record ManagerStep(Instant at, long managerId, ManagerAction action, When when) implements Command {
}

record GrantStep(
        Instant at,
        long managerId,
        RestrictionScope scope,
        long subjectId,
        BigDecimal amount,
        When when
) implements Command {
}

record MaintainStep(Instant at, RestrictionScope scope, long subjectId) implements Command {
}

record ConcurrentStep(List<ReturnStep> steps) implements Command {
    ConcurrentStep {
        steps = List.copyOf(steps);
    }
}
