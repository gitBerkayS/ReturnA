package com.returna.oraclepossim.service.behaviour;

import com.returna.oraclepossim.model.transaction.TenderType;
import com.returna.oraclepossim.service.behaviour.BehaviourInput.Approval;
import com.returna.oraclepossim.service.behaviour.BehaviourInput.Attempt;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.returna.oraclepossim.service.behaviour.BehaviourIds.AMOUNT_ANOMALY;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.CASHIER_VELOCITY;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.CORRELATED_HISTORY_VALUE;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.CORRELATED_TENDER_VELOCITY;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.DENIED_RETRY;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.ELEVATED;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.FREQUENT_RETURN;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.HIGH_PRIORITY_REVIEW;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.MANAGER_APPROVAL_RECOMMENDED;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.NORMAL;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.REPEAT_SKU;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.SPLIT_SEQUENCE;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.TENDER_DIVERGENCE;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.TX_HIGH_VALUE;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.TX_NO_CUSTOMER;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.TX_SHORT_WINDOW_OPENED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BehaviourMathTest {

    private static final Instant T0 = Instant.parse("2026-06-01T15:00:00Z");
    private static final long CUSTOMER = 1L;
    private static final long EMPLOYEE = 7L;
    private static final long MANAGER = 9L;

    private final BehaviourPolicy policy = new BehaviourPolicy();
    private final BehaviourMath math = new BehaviourMath(policy);

    @Test
    void provisionalThresholdsAndWeightsAreVersioned() {
        assertEquals(BehaviourPolicy.DEFAULT_VERSION, policy.getPolicyVersion());
        assertEquals(20, policy.getElevatedAt());
        assertEquals(40, policy.getManagerAt());
        assertEquals(70, policy.getHighPriorityAt());
        assertEquals(100, policy.getScopeCap());
        assertEquals(30, policy.getTransactionCap());
        assertEquals(0, new BigDecimal("200").compareTo(policy.getHighValueAmount()));
        assertEquals(8, policy.getFrequentBase());
        assertEquals(6, policy.getFrequentIncrement());
        assertEquals(2, policy.getFrequentAllowance());
        assertEquals(40, policy.getHistoryCap());
        assertEquals(90, policy.getHistoryWindowDays());
        assertEquals(12, policy.getTenderBase());
        assertEquals(4, policy.getVelocityBase());
        assertEquals(12, policy.getVelocityCap());
        assertEquals(24, policy.getSplitBase());
        assertEquals("returna-behaviour-v1.1", BehaviourPolicy.DEFAULT_VERSION);
    }

    @Test
    void oneSuspiciousRefundIsElevatedOnItsOwnAndDoesNotCreateCumulativeRisk() {
        Attempt refund = basket(1, T0, "299.99", true, false, false, true, false);
        BehaviourResult result = score(T0, 1, CUSTOMER, List.of(refund), List.of());

        assertEquals(20, result.transactionScore());
        assertEquals(0, result.customerScore());
        assertEquals(0, result.employeeScore());
        assertEquals(ELEVATED, result.recommendation());
        assertEquals(NORMAL, result.customerRecommendation());
        assertEquals(NORMAL, result.employeeRecommendation());
        assertTrue(result.contributions().stream().noneMatch(row -> "CUSTOMER".equals(row.scope())));
        assertFalse(result.recommendation().equals("DENY"));
    }

    @Test
    void repeatedFrequentReturnsReachManagerOnTheFifthAndNotBefore() {
        BehaviourResult third = score(T0.plus(2, ChronoUnit.DAYS), 3, CUSTOMER, series(3), List.of());
        BehaviourResult fourth = score(T0.plus(3, ChronoUnit.DAYS), 4, CUSTOMER, series(4), List.of());
        BehaviourResult fifth = score(T0.plus(4, ChronoUnit.DAYS), 5, CUSTOMER, series(5), List.of());

        assertEquals(8, third.customerScore());
        assertEquals(NORMAL, third.recommendation());
        assertEquals(22, fourth.customerScore());
        assertEquals(ELEVATED, fourth.recommendation());
        assertEquals(40, fifth.customerScore());
        assertEquals(42, fifth.customerRawScore());
        assertEquals(MANAGER_APPROVAL_RECOMMENDED, fifth.recommendation());
        assertEquals(8, included(fifth, FREQUENT_RETURN, 1));
        assertEquals(14, included(fifth, FREQUENT_RETURN, 2));
        assertEquals(18, included(fifth, FREQUENT_RETURN, 3));
        assertEquals(0, fifth.employeeScore());
        assertEquals(0, fifth.transactionScore());
    }

    @Test
    void lowValueReturnsAccumulateToTheSameManagerLine() {
        List<Attempt> returns = new ArrayList<>();
        for (int index = 1; index <= 5; index++) {
            returns.add(settled(index, T0.plus(index - 1, ChronoUnit.DAYS), "12.50", "sku-" + index));
        }
        BehaviourResult result = score(T0.plus(4, ChronoUnit.DAYS), 5, CUSTOMER, returns, List.of());

        assertEquals(0, result.transactionScore());
        assertEquals(40, result.customerScore());
        assertEquals(MANAGER_APPROVAL_RECOMMENDED, result.recommendation());
        assertTrue(result.contributions().stream().noneMatch(row -> row.anomalyId().equals(TX_HIGH_VALUE)));
    }

    @Test
    void frequencyAndAmountTogetherCrossTheManagerLineBeforeEitherAlone() {
        List<Attempt> prior = List.of(
                settled(1, T0, "40.00", "a"),
                settled(2, T0.plus(1, ChronoUnit.DAYS), "40.00", "b"),
                settled(3, T0.plus(2, ChronoUnit.DAYS), "40.00", "c"));
        Attempt large = settled(4, T0.plus(3, ChronoUnit.DAYS), "80.00", "d");
        Attempt under = settled(4, T0.plus(3, ChronoUnit.DAYS), "79.99", "d");

        BehaviourResult together = score(large.decisionAt(), 4, CUSTOMER, concat(prior, large), List.of());
        BehaviourResult frequencyOnly = score(under.decisionAt(), 4, CUSTOMER, concat(prior, under), List.of());

        assertEquals(22, frequencyOnly.customerScore());
        assertEquals(ELEVATED, frequencyOnly.recommendation());
        assertEquals(10, included(together, AMOUNT_ANOMALY, 1));
        assertEquals(10, included(together, CORRELATED_HISTORY_VALUE, 1));
        assertEquals(42, together.customerScore());
        assertEquals(MANAGER_APPROVAL_RECOMMENDED, together.recommendation());
    }

    @Test
    void repeatedSkuSharesTheHistoryCapAndKeepsTheEarliestOccurrence() {
        List<Attempt> four = new ArrayList<>();
        for (int index = 1; index <= 4; index++) {
            four.add(settled(index, T0.plus(index, ChronoUnit.DAYS), "10.00", "SAME"));
        }
        BehaviourResult third = score(T0.plus(3, ChronoUnit.DAYS), 3, CUSTOMER, four.subList(0, 3), List.of());
        BehaviourResult fourth = score(T0.plus(4, ChronoUnit.DAYS), 4, CUSTOMER, four, List.of());

        assertEquals(30, third.customerScore());
        assertEquals(ELEVATED, third.recommendation());
        assertEquals(40, fourth.customerScore());
        assertEquals(MANAGER_APPROVAL_RECOMMENDED, fourth.recommendation());
        assertEquals(8, included(fourth, REPEAT_SKU, 1));
        assertEquals(0, fourth.employeeScore());
    }

    @Test
    void scoreFallsWhenTheOldestReturnLeavesTheWindow() {
        BehaviourResult inside = score(T0.plus(4, ChronoUnit.DAYS), 5, CUSTOMER, series(5), List.of());
        Instant expired = T0.plus(90, ChronoUnit.DAYS).plusSeconds(1);
        BehaviourResult later = score(expired, 5, CUSTOMER, series(5), List.of());

        assertEquals(40, inside.customerScore());
        assertEquals(22, later.customerScore());
        assertEquals(ELEVATED, later.recommendation());
        assertEquals(2, later.contributions().stream().filter(row -> row.anomalyId().equals(FREQUENT_RETURN)).count());
    }

    @Test
    void duplicateAttemptsAndRepeatedEvaluationDoNotIncreaseTheScore() {
        List<Attempt> three = series(3);
        List<Attempt> duplicated = new ArrayList<>(three);
        duplicated.add(three.get(2));
        BehaviourResult once = score(T0.plus(2, ChronoUnit.DAYS), 3, CUSTOMER, three, List.of());
        BehaviourResult twice = score(T0.plus(2, ChronoUnit.DAYS), 3, CUSTOMER, duplicated, List.of());
        BehaviourResult again = score(T0.plus(2, ChronoUnit.DAYS), 3, CUSTOMER, three, List.of());

        assertEquals(once, twice);
        assertEquals(once, again);
        assertEquals(8, once.customerScore());
    }

    @Test
    void concurrentEvaluationsOfTheSameAttemptsMatch() throws Exception {
        BehaviourInput input = new BehaviourInput(
                T0.plus(4, ChronoUnit.DAYS), ZoneOffset.UTC, 5, CUSTOMER, EMPLOYEE, series(5), List.of());
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Future<BehaviourResult>> results = new ArrayList<>();
            for (int index = 0; index < 8; index++) {
                results.add(pool.submit(() -> math.evaluate(input)));
            }
            BehaviourResult first = results.get(0).get();
            for (Future<BehaviourResult> result : results) {
                assertEquals(first, result.get());
            }
            assertEquals(40, first.customerScore());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void aLargeRefundDoesNotCreateCumulativePoints() {
        BehaviourResult large = score(T0, 1, CUSTOMER, List.of(settled(1, T0, "1500.00", "jacket")), List.of());
        BehaviourResult flagged = score(T0, 1, CUSTOMER, List.of(settled(1, T0, "200.00", "jacket")), List.of());
        BehaviourResult under = score(T0, 1, CUSTOMER, List.of(settled(1, T0, "199.99", "jacket")), List.of());

        assertEquals(0, large.customerScore());
        assertEquals(0, large.employeeScore());
        assertEquals(8, large.transactionScore());
        assertEquals(8, flagged.transactionScore());
        assertEquals(0, under.transactionScore());
        assertEquals(NORMAL, large.recommendation());
        assertEquals(1, large.contributions().size());
        assertEquals(TX_HIGH_VALUE, large.contributions().get(0).anomalyId());
    }

    @Test
    void scopeAndTransactionCapsBind() {
        BehaviourPolicy custom = new BehaviourPolicy();
        custom.setFrequentAllowance(0);
        custom.setFrequentBase(150);
        custom.setFrequentIncrement(0);
        custom.setFrequentMax(150);
        custom.setHistoryCap(150);
        custom.setScopeCap(100);
        BehaviourResult capped = new BehaviourMath(custom).evaluate(input(T0, 1, CUSTOMER, EMPLOYEE,
                List.of(settled(1, T0, "10.00", "a")), List.of()));
        assertEquals(150, capped.customerRawScore());
        assertEquals(100, capped.customerScore());
        assertEquals(HIGH_PRIORITY_REVIEW, capped.recommendation());

        Attempt stacked = new Attempt(1, null, EMPLOYEE, 50L, T0, BehaviourAttemptStatus.COMPLETED,
                new BigDecimal("200.00"), TenderType.CASH, TenderType.CASH, List.of("sku"), List.of("e"),
                true, true, true, true, T0.minus(Duration.ofDays(1)), T0);
        BehaviourResult transaction = score(T0, 1, null, List.of(stacked), List.of());
        assertEquals(34, transaction.transactionRawScore());
        assertEquals(30, transaction.transactionScore());
        assertEquals(0, included(transaction, TX_NO_CUSTOMER, 1));
        assertNull(transaction.customerScore());
    }

    @Test
    void bandsFollowTheConfiguredThresholds() {
        assertEquals(NORMAL, band(19));
        assertEquals(ELEVATED, band(20));
        assertEquals(ELEVATED, band(39));
        assertEquals(MANAGER_APPROVAL_RECOMMENDED, band(40));
        assertEquals(MANAGER_APPROVAL_RECOMMENDED, band(69));
        assertEquals(HIGH_PRIORITY_REVIEW, band(70));
    }

    @Test
    void splitBoundariesAndRepetition() {
        Attempt first = settled(1, T0, "150.00", "a");
        Attempt onTheMinute = settled(2, T0.plus(30, ChronoUnit.MINUTES), "50.00", "b");
        Attempt under = settled(2, T0.plus(30, ChronoUnit.MINUTES), "49.99", "b");
        Attempt past = settled(2, T0.plus(30, ChronoUnit.MINUTES).plusSeconds(1), "50.00", "b");

        BehaviourResult split = score(onTheMinute.decisionAt(), 2, CUSTOMER, List.of(first, onTheMinute), List.of());
        BehaviourResult shortSum = score(under.decisionAt(), 2, CUSTOMER, List.of(first, under), List.of());
        BehaviourResult late = score(past.decisionAt(), 2, CUSTOMER, List.of(first, past), List.of());
        assertEquals(24, split.customerScore());
        assertEquals(ELEVATED, split.recommendation());
        assertEquals(0, shortSum.customerScore());
        assertEquals(0, late.customerScore());

        BehaviourPolicy splitsOnly = new BehaviourPolicy();
        splitsOnly.setFrequentAllowance(100);
        Attempt third = settled(3, T0.plus(1, ChronoUnit.DAYS), "150.00", "c");
        Attempt fourth = settled(4, T0.plus(1, ChronoUnit.DAYS).plus(30, ChronoUnit.MINUTES), "50.00", "d");
        BehaviourResult repeated = new BehaviourMath(splitsOnly).evaluate(input(
                fourth.decisionAt(), 4, CUSTOMER, EMPLOYEE, List.of(first, onTheMinute, third, fourth), List.of()));
        assertEquals(48, repeated.customerScore());
        assertEquals(MANAGER_APPROVAL_RECOMMENDED, repeated.recommendation());
        assertEquals(24, included(repeated, SPLIT_SEQUENCE, 1));
        assertEquals(24, included(repeated, SPLIT_SEQUENCE, 2));
    }

    @Test
    void anonymousSalesAreNotPooledAndAMissingCustomerIsNotAnEmployeePoint() {
        List<Attempt> anonymous = new ArrayList<>();
        for (int index = 1; index <= 5; index++) {
            anonymous.add(new Attempt(index, null, EMPLOYEE, 100L + index, T0, BehaviourAttemptStatus.COMPLETED,
                    new BigDecimal("12.50"), TenderType.CASH, TenderType.CASH, List.of("sku-" + index), List.of(),
                    false, false, false, false, T0.minus(Duration.ofDays(3)), T0));
        }
        BehaviourResult result = score(T0, 5, null, anonymous, List.of());

        assertNull(result.customerScore());
        assertNull(result.customerRecommendation());
        assertEquals(4, result.employeeScore());
        assertEquals(NORMAL, result.recommendation());
        assertEquals(4, included(result, TX_NO_CUSTOMER, 1));
        assertEquals("EMPLOYEE", view(result, CASHIER_VELOCITY, 1).scope());
        assertTrue(result.contributions().stream().noneMatch(row -> "CUSTOMER".equals(row.scope())));
    }

    @Test
    void tenderDivergenceBelongsToTheOpenerAndEscalatesUntilTheFamilyCap() {
        BehaviourResult once = score(T0, 1, CUSTOMER, List.of(divergent(1, T0, TenderType.CASH)), List.of());
        BehaviourResult credit = score(T0, 1, CUSTOMER, List.of(divergent(1, T0, TenderType.STORE_CREDIT)), List.of());
        BehaviourResult sameTender = score(T0, 1, CUSTOMER,
                List.of(settled(1, T0, "40.00", "a")), List.of());
        BehaviourResult cardToCard = score(T0, 1, CUSTOMER, List.of(new Attempt(
                1, CUSTOMER, EMPLOYEE, 100L, T0, BehaviourAttemptStatus.COMPLETED, new BigDecimal("40.00"),
                TenderType.ORIGINAL_CARD, TenderType.ORIGINAL_CARD, List.of("a"), List.of(),
                false, false, false, false, T0.minus(Duration.ofDays(2)), T0)), List.of());
        List<Attempt> three = List.of(
                divergent(1, T0, TenderType.CASH),
                divergent(2, T0.plus(1, ChronoUnit.DAYS), TenderType.CASH),
                divergent(3, T0.plus(2, ChronoUnit.DAYS), TenderType.CASH));
        BehaviourResult repeated = score(T0.plus(2, ChronoUnit.DAYS), 3, CUSTOMER, three, List.of());
        Instant expired = T0.plus(7, ChronoUnit.DAYS).plusSeconds(1);
        BehaviourResult aged = score(expired, 3, CUSTOMER, three, List.of());

        assertEquals(0, once.customerScore());
        assertEquals(12, once.employeeScore());
        assertEquals(NORMAL, once.recommendation());
        assertEquals(EMPLOYEE, once.employeeId());
        assertEquals(12, credit.employeeScore());
        assertEquals(0, sameTender.employeeScore());
        assertEquals(0, cardToCard.employeeScore());
        assertEquals(48, repeated.employeeScore());
        assertEquals(56, repeated.employeeRawScore());
        assertEquals(MANAGER_APPROVAL_RECOMMENDED, repeated.employeeRecommendation());
        assertEquals(32, aged.employeeScore());
        assertEquals(ELEVATED, aged.employeeRecommendation());
    }

    @Test
    void velocityAloneStaysNormalAndCorrelationWithTenderCanReachHighPriority() {
        List<Attempt> busy = new ArrayList<>();
        for (int index = 1; index <= 7; index++) {
            busy.add(new Attempt(index, 100L + index, EMPLOYEE, 200L + index, T0.plus(index, ChronoUnit.MINUTES),
                    BehaviourAttemptStatus.COMPLETED, new BigDecimal("10.00"), TenderType.CASH, TenderType.CASH,
                    List.of("sku-" + index), List.of(), false, false, false, false,
                    T0.minus(Duration.ofDays(2)), T0));
        }
        BehaviourResult velocity = score(T0.plus(7, ChronoUnit.MINUTES), 7, 107L, busy, List.of());
        assertEquals(12, velocity.employeeScore());
        assertEquals(NORMAL, velocity.employeeRecommendation());
        assertEquals(0, velocity.customerScore());

        List<Attempt> mixed = new ArrayList<>(busy.subList(0, 4));
        mixed.add(divergentCustomer(5, T0.plus(5, ChronoUnit.MINUTES), 105L));
        BehaviourResult correlated = score(T0.plus(5, ChronoUnit.MINUTES), 5, 105L, mixed, List.of());
        assertEquals(4, included(correlated, CASHIER_VELOCITY, 1));
        assertEquals(12, included(correlated, TENDER_DIVERGENCE, 1));
        assertEquals(16, included(correlated, CORRELATED_TENDER_VELOCITY, 1));
        assertEquals(32, correlated.employeeScore());
        assertEquals(ELEVATED, correlated.employeeRecommendation());

        List<Attempt> severe = new ArrayList<>(busy.subList(0, 4));
        severe.add(divergentCustomer(5, T0.plus(5, ChronoUnit.MINUTES), 105L));
        severe.add(divergentCustomer(6, T0.plus(6, ChronoUnit.MINUTES), 106L));
        severe.add(divergentCustomer(7, T0.plus(7, ChronoUnit.MINUTES), 107L));
        BehaviourResult priority = score(T0.plus(7, ChronoUnit.MINUTES), 7, 107L, severe, List.of());
        assertEquals(76, priority.employeeScore());
        assertEquals(HIGH_PRIORITY_REVIEW, priority.recommendation());
        assertEquals(0, priority.customerScore());
    }

    @Test
    void aDenialIsNotItselfAnOccurrenceAndALaterReturnIs() {
        Attempt denied = denied(1, T0, 100L);
        BehaviourResult first = score(T0, 1, CUSTOMER, List.of(denied), List.of());
        assertEquals(0, first.customerScore());
        assertTrue(first.contributions().stream().noneMatch(row -> row.anomalyId().equals(FREQUENT_RETURN)));
        assertTrue(first.contributions().stream().noneMatch(row -> row.anomalyId().equals(DENIED_RETRY)));

        Attempt retry = settled(2, T0.plus(7, ChronoUnit.DAYS), "20.00", "other");
        BehaviourResult onTime = score(retry.decisionAt(), 2, CUSTOMER, List.of(denied, retry), List.of());
        Attempt lateRetry = settled(2, T0.plus(7, ChronoUnit.DAYS).plusSeconds(1), "20.00", "other");
        BehaviourResult late = score(lateRetry.decisionAt(), 2, CUSTOMER, List.of(denied, lateRetry), List.of());
        assertEquals(12, onTime.customerScore());
        assertEquals(NORMAL, onTime.recommendation());
        assertEquals("CUSTOMER", view(onTime, DENIED_RETRY, 1).scope());
        assertEquals(0, late.customerScore());

        List<Attempt> anonymous = List.of(
                new Attempt(1, null, EMPLOYEE, 55L, T0, BehaviourAttemptStatus.DENIED, new BigDecimal("20.00"),
                        TenderType.CASH, TenderType.CASH, List.of("a"), List.of(), false, false, false, false, T0, T0),
                new Attempt(2, null, EMPLOYEE, 55L, T0.plus(1, ChronoUnit.HOURS), BehaviourAttemptStatus.COMPLETED,
                        new BigDecimal("20.00"), TenderType.CASH, TenderType.CASH, List.of("a"), List.of(),
                        false, false, false, false, T0, T0));
        BehaviourResult employeeRetry = score(T0.plus(1, ChronoUnit.HOURS), 2, null, anonymous, List.of());
        assertNull(employeeRetry.customerScore());
        assertEquals(12, employeeRetry.employeeScore());
        assertEquals("EMPLOYEE", view(employeeRetry, DENIED_RETRY, 1).scope());

        List<Attempt> unrelated = List.of(
                new Attempt(1, null, EMPLOYEE, 55L, T0, BehaviourAttemptStatus.DENIED, new BigDecimal("20.00"),
                        TenderType.CASH, TenderType.CASH, List.of("a"), List.of(), false, false, false, false, T0, T0),
                new Attempt(2, null, EMPLOYEE, 56L, T0.plus(1, ChronoUnit.HOURS), BehaviourAttemptStatus.COMPLETED,
                        new BigDecimal("20.00"), TenderType.CASH, TenderType.CASH, List.of("b"), List.of(),
                        false, false, false, false, T0, T0));
        assertEquals(0, score(T0.plus(1, ChronoUnit.HOURS), 2, null, unrelated, List.of()).employeeScore());
    }

    @Test
    void managerApprovalKeepsTheHistoryAndDoesNotAddPoints() {
        List<Attempt> three = series(3);
        Approval approval = new Approval(3, CUSTOMER, EMPLOYEE, T0.plus(2, ChronoUnit.DAYS).plus(1, ChronoUnit.HOURS));
        Attempt fourth = settled(4, T0.plus(3, ChronoUnit.DAYS), "10.00", "sku-4");
        BehaviourResult without = score(fourth.decisionAt(), 4, CUSTOMER, concat(three, fourth), List.of());
        BehaviourResult with = score(fourth.decisionAt(), 4, CUSTOMER, concat(three, fourth), List.of(approval));

        assertEquals(8, score(T0.plus(2, ChronoUnit.DAYS), 3, CUSTOMER, three, List.of(approval)).customerScore());
        assertEquals(22, without.customerScore());
        assertEquals(without, with);
        assertEquals(0, view(with, FREQUENT_RETURN, 2).interventionPoints());
        assertEquals(ELEVATED, with.recommendation());
        assertEquals(EMPLOYEE, with.employeeId());
        assertFalse(with.employeeId() == MANAGER);
    }

    @Test
    void twoElevatedScopesRecommendManagerWithoutAddingTheScores() {
        List<Attempt> prior = List.of(
                settled(1, T0, "150.00", "a"),
                settled(2, T0.plus(1, ChronoUnit.DAYS), "150.00", "b"),
                settled(3, T0.plus(2, ChronoUnit.DAYS), "150.00", "c"));
        Attempt current = basket(4, T0.plus(3, ChronoUnit.DAYS), "299.99", true, false, false, true, false);
        BehaviourResult result = score(current.decisionAt(), 4, CUSTOMER, concat(prior, current), List.of());

        assertEquals(20, result.transactionScore());
        assertEquals(22, result.customerScore());
        assertEquals(0, result.employeeScore());
        assertEquals(ELEVATED, result.customerRecommendation());
        assertEquals(NORMAL, result.employeeRecommendation());
        assertEquals(MANAGER_APPROVAL_RECOMMENDED, result.recommendation());
    }

    @Test
    void mildTransactionContextDoesNotPushAnElevatedCustomerOverTheManagerLine() {
        BehaviourPolicy custom = new BehaviourPolicy();
        custom.setFrequentAllowance(0);
        custom.setFrequentBase(39);
        custom.setFrequentIncrement(0);
        custom.setFrequentMax(39);
        custom.setHistoryCap(39);
        Attempt current = settled(1, T0, "200.00", "a");
        BehaviourResult result = new BehaviourMath(custom).evaluate(
                input(T0, 1, CUSTOMER, EMPLOYEE, List.of(current), List.of()));

        assertEquals(8, result.transactionScore());
        assertEquals(39, result.customerScore());
        assertEquals(ELEVATED, result.customerRecommendation());
        assertEquals(ELEVATED, result.recommendation());
    }

    @Test
    void customerAndEmployeeBothAtManagerBecomeHighPriorityWithoutAdding() {
        List<Attempt> five = new ArrayList<>();
        for (int index = 1; index <= 5; index++) {
            five.add(divergent(index, T0.plus(index - 1, ChronoUnit.DAYS), TenderType.CASH));
        }
        BehaviourResult result = score(T0.plus(4, ChronoUnit.DAYS), 5, CUSTOMER, five, List.of());

        assertEquals(0, result.transactionScore());
        assertEquals(40, result.customerScore());
        assertEquals(48, result.employeeScore());
        assertEquals(MANAGER_APPROVAL_RECOMMENDED, result.customerRecommendation());
        assertEquals(MANAGER_APPROVAL_RECOMMENDED, result.employeeRecommendation());
        assertEquals(HIGH_PRIORITY_REVIEW, result.recommendation());
    }

    @Test
    void futureAttemptsAreExcludedAndALaterEvaluationStillSeesThem() {
        Attempt first = settled(1, T0, "10.00", "a");
        Attempt second = settled(2, T0.plus(1, ChronoUnit.DAYS), "10.00", "b");
        Attempt third = settled(3, T0.plus(2, ChronoUnit.DAYS), "10.00", "c");
        BehaviourResult beforeTheThird = score(T0.plus(1, ChronoUnit.DAYS), 2, CUSTOMER, List.of(first, second, third), List.of());
        BehaviourResult onceTheThirdExists = score(T0.plus(2, ChronoUnit.DAYS), 3, CUSTOMER, List.of(first, second, third), List.of());
        BehaviourResult delayed = score(T0.plus(5, ChronoUnit.DAYS), 3, CUSTOMER, List.of(first, second, third), List.of());
        Attempt futureOnly = settled(9, T0.plusSeconds(1), "200.00", "future");
        BehaviourResult future = score(T0, 9, CUSTOMER, List.of(futureOnly), List.of());

        assertEquals(0, beforeTheThird.customerScore());
        assertTrue(beforeTheThird.contributions().stream().noneMatch(row -> Long.valueOf(3L).equals(row.sourceReturnId())));
        assertEquals(8, onceTheThirdExists.customerScore());
        assertEquals(8, delayed.customerScore());
        assertTrue(future.contributions().isEmpty());
        assertEquals(0, future.transactionScore());
    }

    @Test
    void aCandidateCountsWithHeldHistoryAndDoesNotCountAsCompletedVelocity() {
        List<Attempt> history = new ArrayList<>();
        for (int index = 1; index <= 4; index++) {
            history.add(settled(index, T0.plus(index, ChronoUnit.HOURS), "10.00", "sku-" + index));
        }
        Attempt candidate = new Attempt(5, CUSTOMER, EMPLOYEE, 105L, T0.plus(5, ChronoUnit.HOURS),
                BehaviourAttemptStatus.CANDIDATE, new BigDecimal("10.00"), TenderType.CASH, TenderType.CASH,
                List.of("sku-5"), List.of(), false, false, false, false,
                T0.minus(Duration.ofDays(30)), T0);
        Attempt held = new Attempt(5, CUSTOMER, EMPLOYEE, 105L, candidate.decisionAt(),
                BehaviourAttemptStatus.PENDING_MANAGER, candidate.amount(), TenderType.CASH, TenderType.CASH,
                List.of("sku-5"), List.of(), false, false, false, false,
                candidate.saleOccurredAt(), candidate.returnOccurredAt());
        Attempt completed = settled(5, candidate.decisionAt(), "10.00", "sku-5");

        BehaviourResult asCandidate = score(candidate.decisionAt(), 5, CUSTOMER, concat(history, candidate), List.of());
        BehaviourResult asHeld = score(candidate.decisionAt(), 5, CUSTOMER, concat(history, held), List.of());
        BehaviourResult asCompleted = score(candidate.decisionAt(), 5, CUSTOMER, concat(history, completed), List.of());

        assertEquals(asHeld.customerScore(), asCandidate.customerScore());
        assertEquals(0, asCandidate.employeeScore());
        assertEquals(asHeld.employeeScore(), asCandidate.employeeScore());
        assertEquals(40, asCandidate.customerScore());
        assertTrue(asCompleted.employeeScore() > 0);
        assertEquals(asCandidate.recommendation(), asHeld.recommendation());
    }

    @Test
    void shortWindowMatchesTheInclusiveSevenDayBoundary() {
        assertTrue(signal(T0, T0.plus(7, ChronoUnit.DAYS), true));
        assertFalse(signal(T0, T0.plus(7, ChronoUnit.DAYS).plusSeconds(1), true));
        assertFalse(signal(T0, T0.minusSeconds(1), true));
        assertFalse(signal(null, T0, true));
        Attempt noSale = new Attempt(1, CUSTOMER, EMPLOYEE, null, T0, BehaviourAttemptStatus.COMPLETED,
                new BigDecimal("12.50"), null, TenderType.STORE_CREDIT, List.of("BOTTLE-003"), List.of(),
                true, false, false, false, null, T0);
        BehaviourResult blind = score(T0, 1, CUSTOMER, List.of(noSale), List.of());
        assertFalse(blind.contributions().stream().anyMatch(row ->
                TX_SHORT_WINDOW_OPENED.equals(row.anomalyId()) || TENDER_DIVERGENCE.equals(row.anomalyId())
                        || TX_NO_CUSTOMER.equals(row.anomalyId())));
        assertFalse(signal(T0, T0.plus(1, ChronoUnit.DAYS), false));
    }

    @Test
    void anotherCashiersDivergenceIsNotChargedToThisEmployee() {
        Attempt theirs = new Attempt(1, 2L, MANAGER, 80L, T0, BehaviourAttemptStatus.COMPLETED,
                new BigDecimal("40.00"), TenderType.ORIGINAL_CARD, TenderType.CASH, List.of("a"), List.of(),
                false, false, false, false, T0.minus(Duration.ofDays(1)), T0);
        Attempt ours = settled(2, T0.plus(1, ChronoUnit.HOURS), "15.00", "b");
        BehaviourResult result = score(ours.decisionAt(), 2, CUSTOMER, List.of(theirs, ours), List.of());
        assertEquals(0, result.employeeScore());
        assertEquals(EMPLOYEE, result.employeeId());
    }

    private String band(int points) {
        BehaviourPolicy custom = new BehaviourPolicy();
        custom.setFrequentAllowance(0);
        custom.setFrequentBase(points);
        custom.setFrequentIncrement(0);
        custom.setFrequentMax(points);
        custom.setHistoryCap(points);
        custom.setScopeCap(100);
        BehaviourResult result = new BehaviourMath(custom).evaluate(input(
                T0, 1, CUSTOMER, EMPLOYEE, List.of(settled(1, T0, "10.00", "a")), List.of()));
        assertEquals(points, result.customerScore());
        return result.recommendation();
    }

    private boolean signal(Instant saleAt, Instant returnAt, boolean opened) {
        Attempt attempt = new Attempt(1, CUSTOMER, EMPLOYEE, 100L, returnAt == null ? T0 : returnAt,
                BehaviourAttemptStatus.COMPLETED, new BigDecimal("10.00"), TenderType.CASH, TenderType.CASH,
                List.of("a"), List.of(), opened, false, false, false, saleAt, returnAt);
        Instant evaluatedAt = attempt.decisionAt();
        return score(evaluatedAt, 1, CUSTOMER, List.of(attempt), List.of()).transactionScore() == policy.getTxShortWindow();
    }

    private List<Attempt> series(int count) {
        List<Attempt> attempts = new ArrayList<>();
        for (int index = 1; index <= count; index++) {
            attempts.add(settled(index, T0.plus(index - 1, ChronoUnit.DAYS), "10.00", "sku-" + index));
        }
        return attempts;
    }

    private Attempt settled(long id, Instant at, String amount, String sku) {
        return new Attempt(id, CUSTOMER, EMPLOYEE, 100L + id, at, BehaviourAttemptStatus.COMPLETED,
                new BigDecimal(amount), TenderType.CASH, TenderType.CASH, List.of(sku), List.of("event-" + id),
                false, false, false, false, at.minus(Duration.ofDays(30)), at.minus(Duration.ofDays(1)));
    }

    private Attempt divergent(long id, Instant at, TenderType refund) {
        return new Attempt(id, CUSTOMER, EMPLOYEE, 300L + id, at, BehaviourAttemptStatus.COMPLETED,
                new BigDecimal("40.00"), TenderType.ORIGINAL_CARD, refund, List.of("sku-" + id),
                List.of("event-" + id), false, false, false, false,
                at.minus(Duration.ofDays(10)), at.minus(Duration.ofDays(1)));
    }

    private Attempt divergentCustomer(long id, Instant at, long customer) {
        return new Attempt(id, customer, EMPLOYEE, 300L + id, at, BehaviourAttemptStatus.COMPLETED,
                new BigDecimal("40.00"), TenderType.ORIGINAL_CARD, TenderType.CASH, List.of("sku-" + id),
                List.of("event-" + id), false, false, false, false,
                at.minus(Duration.ofDays(10)), at.minus(Duration.ofDays(1)));
    }

    private Attempt denied(long id, Instant at, long saleId) {
        return new Attempt(id, CUSTOMER, EMPLOYEE, saleId, at, BehaviourAttemptStatus.DENIED,
                new BigDecimal("20.00"), TenderType.CASH, TenderType.CASH, List.of("sku"), List.of(),
                false, false, false, false, at.minus(Duration.ofDays(2)), at);
    }

    private Attempt basket(long id, Instant at, String amount, boolean opened, boolean damaged, boolean wrong,
                           boolean highRisk, boolean anonymous) {
        return new Attempt(id, anonymous ? null : CUSTOMER, EMPLOYEE, 100L, at, BehaviourAttemptStatus.COMPLETED,
                new BigDecimal(amount), TenderType.CASH, TenderType.CASH, List.of("SONY"), List.of("event"),
                opened, damaged, wrong, highRisk, at.minus(Duration.ofDays(1)), at);
    }

    private BehaviourResult score(Instant at, long current, Long customer, List<Attempt> attempts,
                                  List<Approval> approvals) {
        return math.evaluate(input(at, current, customer, EMPLOYEE, attempts, approvals));
    }

    private static BehaviourInput input(Instant at, long current, Long customer, long employee,
                                        List<Attempt> attempts, List<Approval> approvals) {
        return new BehaviourInput(at, ZoneOffset.UTC, current, customer, employee, attempts, approvals);
    }

    private static List<Attempt> concat(List<Attempt> prior, Attempt next) {
        List<Attempt> all = new ArrayList<>(prior);
        all.add(next);
        return all;
    }

    private static int included(BehaviourResult result, String anomaly, int occurrence) {
        return view(result, anomaly, occurrence).includedPoints();
    }

    private static BehaviourContributionView view(BehaviourResult result, String anomaly, int occurrence) {
        return result.contributions().stream()
                .filter(row -> row.anomalyId().equals(anomaly) && row.occurrenceIndex() == occurrence)
                .findFirst()
                .orElseThrow();
    }
}
