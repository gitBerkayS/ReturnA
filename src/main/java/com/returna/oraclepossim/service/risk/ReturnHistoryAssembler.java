package com.returna.oraclepossim.service.risk;

import com.returna.oraclepossim.authorization.ReturnHistorySnapshot;
import com.returna.oraclepossim.model.transaction.RetailTransaction;
import com.returna.oraclepossim.repository.transaction.RetailTransactionRepository;
import com.returna.oraclepossim.service.returns.RefundCalculator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class ReturnHistoryAssembler {

    private final RetailTransactionRepository transactions;

    public ReturnHistoryAssembler(RetailTransactionRepository transactions) {
        this.transactions = transactions;
    }

    @Transactional(readOnly = true)
    public ReturnHistorySnapshot snapshot(RetailTransaction returnTx) {
        Instant returnAt = returnTx.getOccurredAt() == null ? Instant.now() : returnTx.getOccurredAt();
        int cashierCount = cashierCompletedReturnsToday(returnTx, returnAt);
        if (returnTx.getCustomer() == null || returnTx.getCustomer().getId() == null) {
            return new ReturnHistorySnapshot(0, 0, 0, null, cashierCount);
        }
        List<RetailTransaction> prior = transactions.findCompletedReturnsForCustomer(
                returnTx.getCustomer().getId(), returnTx.getId());
        Instant cutoff = returnAt.minus(90, ChronoUnit.DAYS);
        int recent = (int) prior.stream()
                .filter(tx -> tx.getOccurredAt() != null)
                .filter(tx -> !tx.getOccurredAt().isBefore(cutoff) && !tx.getOccurredAt().isAfter(returnAt))
                .count();
        Set<String> skus = returnTx.getLines().stream()
                .map(line -> line.getProduct().getSku())
                .collect(Collectors.toSet());
        int sameSku = (int) prior.stream()
                .filter(tx -> sharesSku(tx, skus))
                .count();
        List<BigDecimal> refunds = prior.stream()
                .map(tx -> RefundCalculator.total(tx.getLines()))
                .toList();
        return new ReturnHistorySnapshot(recent, sameSku, prior.size(), median(refunds), cashierCount);
    }

    private int cashierCompletedReturnsToday(RetailTransaction returnTx, Instant returnAt) {
        if (returnTx.getEmployee() == null || returnTx.getEmployee().getId() == null) {
            return 0;
        }
        ZoneId zone = ZoneId.systemDefault();
        LocalDate day = LocalDate.ofInstant(returnAt, zone);
        Instant start = day.atStartOfDay(zone).toInstant();
        Instant end = day.plusDays(1).atStartOfDay(zone).toInstant();
        return (int) transactions.countCompletedReturnsForEmployeeBetween(
                returnTx.getEmployee().getId(), start, end, returnTx.getId());
    }

    private static boolean sharesSku(RetailTransaction prior, Set<String> skus) {
        return prior.getLines().stream().anyMatch(line -> skus.contains(line.getProduct().getSku()));
    }

    private static BigDecimal median(List<BigDecimal> values) {
        if (values.isEmpty()) {
            return null;
        }
        List<BigDecimal> sorted = new ArrayList<>(values);
        sorted.sort(Comparator.naturalOrder());
        int middle = sorted.size() / 2;
        if (sorted.size() % 2 == 1) {
            return RefundCalculator.money(sorted.get(middle));
        }
        BigDecimal average = sorted.get(middle - 1).add(sorted.get(middle))
                .divide(new BigDecimal("2"), 2, RoundingMode.HALF_UP);
        return RefundCalculator.money(average);
    }
}
