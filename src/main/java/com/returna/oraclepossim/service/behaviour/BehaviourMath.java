package com.returna.oraclepossim.service.behaviour;

import com.returna.oraclepossim.model.transaction.TenderType;
import com.returna.oraclepossim.service.behaviour.BehaviourInput.Attempt;
import com.returna.oraclepossim.service.returns.RefundCalculator;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.returna.oraclepossim.service.behaviour.BehaviourIds.AMOUNT_ANOMALY;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.CASHIER_VELOCITY;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.CORRELATED_HISTORY_SEQUENCE;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.CORRELATED_HISTORY_VALUE;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.CORRELATED_TENDER_VELOCITY;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.DENIED_RETRY;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.ELEVATED;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.FAMILY_ATTEMPT;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.FAMILY_CORRELATION;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.FAMILY_HISTORY;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.FAMILY_SEQUENCE;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.FAMILY_TENDER;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.FAMILY_TRANSACTION;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.FAMILY_VALUE;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.FAMILY_VELOCITY;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.FREQUENT_RETURN;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.HIGH_PRIORITY_REVIEW;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.MANAGER_APPROVAL_RECOMMENDED;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.NORMAL;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.REPEAT_SKU;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.SCOPE_CUSTOMER;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.SCOPE_EMPLOYEE;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.SCOPE_TRANSACTION;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.SPLIT_SEQUENCE;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.TENDER_DIVERGENCE;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.TX_DAMAGED;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.TX_HIGH_RISK_CATEGORY;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.TX_HIGH_VALUE;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.TX_NO_CUSTOMER;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.TX_SHORT_WINDOW_OPENED;
import static com.returna.oraclepossim.service.behaviour.BehaviourIds.TX_WRONG_ITEM;

/**
 * Recomputes behavioural risk from the attempts visible at the evaluation instant.
 * A previous score is not an input, so evaluating the same attempts again cannot add points.
 *
 * <p>For one anomaly, the occurrences are the qualifying returns still inside its window,
 * after any ordinary allowance, ordered by evidence time and return id. Occurrence {@code i}
 * (1-based) contributes {@code min(occurrenceMax, base + increment * (i - 1))}.
 * Each family then keeps at most its cap, reducing the latest contributions first. A scope
 * score is {@code min(scopeCap, sum of that scope's included points)}. Transaction points
 * stay on the transaction scope.
 *
 * <p>The three scores are not added. Each scope is banded on its own score. The recommendation
 * is the highest band. Two independently elevated bands become a manager recommendation, and
 * two bands that are already at the manager line become high-priority review. A manager
 * approval does not add points: it is not evidence that the earlier activity was fraudulent.
 */
@Component
public class BehaviourMath {

    private static final Comparator<Attempt> ATTEMPT_ORDER = Comparator
            .comparing(Attempt::decisionAt)
            .thenComparingLong(Attempt::returnId);

    private static final Comparator<Draft> EARLIEST_FIRST = Comparator
            .comparing((Draft draft) -> draft.evidenceAt)
            .thenComparingLong(draft -> draft.sourceReturnId == null ? Long.MIN_VALUE : draft.sourceReturnId)
            .thenComparingInt(draft -> draft.capOrder)
            .thenComparing(draft -> draft.anomalyId);

    private final BehaviourPolicy policy;

    public BehaviourMath(BehaviourPolicy policy) {
        this.policy = policy;
    }

    public BehaviourResult evaluate(BehaviourInput input) {
        List<Attempt> visible = dedup(input.attempts()).stream()
                .filter(attempt -> !attempt.decisionAt().isAfter(input.evaluatedAt()))
                .sorted(ATTEMPT_ORDER)
                .toList();
        List<Draft> drafts = new ArrayList<>();
        scoreTransaction(input, visible, drafts);
        scoreCustomer(input, visible, drafts);
        scoreEmployee(input, visible, drafts);

        int transactionRaw = awarded(drafts, SCOPE_TRANSACTION);
        Integer customerRaw = input.customerId() == null ? null : awarded(drafts, SCOPE_CUSTOMER);
        int employeeRaw = awarded(drafts, SCOPE_EMPLOYEE);
        reduceFamilies(drafts);
        reduceScope(drafts, SCOPE_CUSTOMER, policy.getScopeCap());
        reduceScope(drafts, SCOPE_EMPLOYEE, policy.getScopeCap());
        int transactionScore = included(drafts, SCOPE_TRANSACTION);
        Integer customerScore = customerRaw == null ? null : included(drafts, SCOPE_CUSTOMER);
        int employeeScore = included(drafts, SCOPE_EMPLOYEE);

        String transactionBand = band(transactionScore);
        String customerBand = customerScore == null ? null : band(customerScore);
        String employeeBand = band(employeeScore);
        List<BehaviourContributionView> views = drafts.stream().map(Draft::view).sorted(OUTPUT).toList();
        return new BehaviourResult(
                policy.getPolicyVersion(),
                input.evaluatedAt(),
                input.zone().getId(),
                input.customerId(),
                input.openerEmployeeId(),
                transactionScore,
                transactionRaw,
                customerScore,
                customerRaw,
                employeeScore,
                employeeRaw,
                recommend(transactionBand, customerBand, employeeBand),
                customerBand,
                employeeBand,
                policy.getElevatedAt(),
                policy.getManagerAt(),
                policy.getHighPriorityAt(),
                policy.getScopeCap(),
                policy.getTransactionCap(),
                views);
    }

    private void scoreTransaction(BehaviourInput input, List<Attempt> visible, List<Draft> drafts) {
        Attempt current = current(input, visible);
        if (current == null) {
            return;
        }
        if (amount(current).compareTo(policy.getHighValueAmount()) >= 0) {
            signal(drafts, TX_HIGH_VALUE, policy.getTxHighValue(), 1, current, input.evaluatedAt(),
                    "Refund total is at least the provisional high-value amount");
        }
        if (openedWithin(current)) {
            signal(drafts, TX_SHORT_WINDOW_OPENED, policy.getTxShortWindow(), 2, current, input.evaluatedAt(),
                    "An opened or used item is being returned within the short window after the sale");
        }
        if (current.wrongItem()) {
            signal(drafts, TX_WRONG_ITEM, policy.getTxWrongItem(), 3, current, input.evaluatedAt(),
                    "A line was returned as the wrong item");
        }
        if (current.damaged()) {
            signal(drafts, TX_DAMAGED, policy.getTxDamaged(), 4, current, input.evaluatedAt(),
                    "A line is damaged or was returned as damaged");
        }
        if (current.highRiskCategory()) {
            signal(drafts, TX_HIGH_RISK_CATEGORY, policy.getTxHighRisk(), 5, current, input.evaluatedAt(),
                    "At least one item is in a high-risk category");
        }
        if (input.customerId() == null) {
            signal(drafts, TX_NO_CUSTOMER, policy.getTxNoCustomer(), 6, current, input.evaluatedAt(),
                    "The original sale has no customer. This is context for the basket, not an employee point");
        }
    }

    private void scoreCustomer(BehaviourInput input, List<Attempt> visible, List<Draft> drafts) {
        if (input.customerId() == null) {
            return;
        }
        List<Attempt> subject = visible.stream()
                .filter(attempt -> input.customerId().equals(attempt.customerId()))
                .toList();
        Instant historyStart = input.evaluatedAt().minus(policy.getHistoryWindowDays(), ChronoUnit.DAYS);
        List<Attempt> history = subject.stream()
                .filter(BehaviourMath::settledOrHeld)
                .filter(attempt -> inRolling(attempt.decisionAt(), historyStart, input.evaluatedAt()))
                .toList();
        occurrences(drafts, SCOPE_CUSTOMER, FREQUENT_RETURN, FAMILY_HISTORY,
                afterAllowance(history, policy.getFrequentAllowance()),
                policy.getFrequentBase(), policy.getFrequentIncrement(), policy.getFrequentMax(), policy.getHistoryCap(),
                historyStart, input.evaluatedAt(), true,
                "Completed or held returns above the ordinary allowance");
        occurrences(drafts, SCOPE_CUSTOMER, REPEAT_SKU, FAMILY_HISTORY, skuRepeats(history),
                policy.getSkuBase(), policy.getSkuIncrement(), policy.getSkuMax(), policy.getHistoryCap(),
                historyStart, input.evaluatedAt(), true,
                "A completed or held return shares a SKU with an earlier one in the same window");
        occurrences(drafts, SCOPE_CUSTOMER, AMOUNT_ANOMALY, FAMILY_VALUE,
                amountAnomalies(subject, historyStart, input.evaluatedAt()),
                policy.getAmountBase(), policy.getAmountIncrement(), policy.getAmountMax(), policy.getValueCap(),
                historyStart, input.evaluatedAt(), true,
                "Refund is at least twice the median of earlier completed refunds");
        Instant splitStart = input.evaluatedAt().minus(policy.getSplitLifetimeDays(), ChronoUnit.DAYS);
        List<Attempt> liveSplits = splits(subject).stream()
                .filter(attempt -> inRolling(attempt.decisionAt(), splitStart, input.evaluatedAt()))
                .toList();
        occurrences(drafts, SCOPE_CUSTOMER, SPLIT_SEQUENCE, FAMILY_SEQUENCE, liveSplits,
                policy.getSplitBase(), policy.getSplitIncrement(), policy.getSplitMax(), policy.getSplitCap(),
                splitStart, input.evaluatedAt(), true,
                "Sub-" + policy.getSplitPieceBelow().toPlainString()
                        + " refunds within " + policy.getSplitDetectionMinutes()
                        + " minutes summed to at least " + policy.getSplitSum().toPlainString());
        Instant retryStart = input.evaluatedAt().minus(policy.getRetryWindowDays(), ChronoUnit.DAYS);
        occurrences(drafts, SCOPE_CUSTOMER, DENIED_RETRY, FAMILY_ATTEMPT, retries(subject, input.evaluatedAt(), true),
                policy.getRetryBase(), policy.getRetryIncrement(), policy.getRetryMax(), policy.getRetryCap(),
                retryStart, input.evaluatedAt(), true,
                "A later return follows a denied return for this customer");
        correlate(drafts, SCOPE_CUSTOMER, FAMILY_HISTORY, FAMILY_VALUE, CORRELATED_HISTORY_VALUE,
                policy.getCorrelationHistoryValue(), input);
        correlate(drafts, SCOPE_CUSTOMER, FAMILY_HISTORY, FAMILY_SEQUENCE, CORRELATED_HISTORY_SEQUENCE,
                policy.getCorrelationHistorySequence(), input);
    }

    private void scoreEmployee(BehaviourInput input, List<Attempt> visible, List<Draft> drafts) {
        List<Attempt> opened = visible.stream()
                .filter(attempt -> attempt.openerEmployeeId() == input.openerEmployeeId())
                .toList();
        Instant tenderStart = input.evaluatedAt().minus(policy.getTenderWindowDays(), ChronoUnit.DAYS);
        List<Attempt> divergent = opened.stream()
                .filter(BehaviourMath::settledOrHeld)
                .filter(attempt -> inRolling(attempt.decisionAt(), tenderStart, input.evaluatedAt()))
                .filter(BehaviourMath::divergentTender)
                .toList();
        occurrences(drafts, SCOPE_EMPLOYEE, TENDER_DIVERGENCE, FAMILY_TENDER, divergent,
                policy.getTenderBase(), policy.getTenderIncrement(), policy.getTenderMax(), policy.getTenderCap(),
                tenderStart, input.evaluatedAt(), true,
                "Sale tender is ORIGINAL_CARD and the refund tender is CASH or STORE_CREDIT");
        LocalDate day = LocalDate.ofInstant(input.evaluatedAt(), input.zone());
        Instant dayStart = day.atStartOfDay(input.zone()).toInstant();
        Instant dayEnd = day.plusDays(1).atStartOfDay(input.zone()).toInstant();
        List<Attempt> today = opened.stream()
                .filter(attempt -> attempt.status() == BehaviourAttemptStatus.COMPLETED)
                .filter(attempt -> !attempt.decisionAt().isBefore(dayStart) && attempt.decisionAt().isBefore(dayEnd))
                .toList();
        occurrences(drafts, SCOPE_EMPLOYEE, CASHIER_VELOCITY, FAMILY_VELOCITY,
                afterAllowance(today, policy.getVelocityAllowance()),
                policy.getVelocityBase(), policy.getVelocityIncrement(), policy.getVelocityMax(), policy.getVelocityCap(),
                dayStart, dayEnd, false,
                "Completed returns opened by this employee above the ordinary daily allowance");
        if (input.customerId() == null) {
            List<Attempt> anonymous = opened.stream().filter(attempt -> attempt.customerId() == null).toList();
            Instant retryStart = input.evaluatedAt().minus(policy.getRetryWindowDays(), ChronoUnit.DAYS);
            occurrences(drafts, SCOPE_EMPLOYEE, DENIED_RETRY, FAMILY_ATTEMPT,
                    retries(anonymous, input.evaluatedAt(), false),
                    policy.getRetryBase(), policy.getRetryIncrement(), policy.getRetryMax(), policy.getRetryCap(),
                    retryStart, input.evaluatedAt(), true,
                    "A later anonymous return follows a denial of the same sale");
        }
        correlate(drafts, SCOPE_EMPLOYEE, FAMILY_TENDER, FAMILY_VELOCITY, CORRELATED_TENDER_VELOCITY,
                policy.getCorrelationTenderVelocity(), input);
    }

    private void occurrences(List<Draft> drafts, String scope, String anomaly, String family, List<Attempt> occurrences,
                             int base, int increment, int max, int familyCap, Instant windowStart, Instant windowEnd,
                             boolean windowEndInclusive, String reason) {
        for (int index = 0; index < occurrences.size(); index++) {
            Attempt attempt = occurrences.get(index);
            int repetition = increment * index;
            int awarded = Math.max(0, Math.min(max, base + repetition));
            drafts.add(new Draft(scope, anomaly, family, attempt, index + 1, base, repetition, 0,
                    awarded, max, familyCap, 0, windowStart, windowEnd, windowEndInclusive,
                    "Return " + attempt.returnId() + " is occurrence " + (index + 1) + " of " + anomaly + ". " + reason));
        }
    }

    private void signal(List<Draft> drafts, String anomaly, int points, int capOrder, Attempt current,
                        Instant evaluatedAt, String reason) {
        drafts.add(new Draft(SCOPE_TRANSACTION, anomaly, FAMILY_TRANSACTION, current, 1, points, 0, 0,
                Math.max(0, points), Math.max(0, points), policy.getTransactionCap(), capOrder,
                evaluatedAt, evaluatedAt, true, reason));
    }

    private void correlate(List<Draft> drafts, String scope, String leftFamily, String rightFamily, String anomaly,
                           int points, BehaviourInput input) {
        Set<Long> left = new HashSet<>();
        for (Draft draft : drafts) {
            if (scope.equals(draft.scope) && leftFamily.equals(draft.family) && draft.sourceReturnId != null) {
                left.add(draft.sourceReturnId);
            }
        }
        List<Attempt> matches = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (Draft draft : drafts) {
            if (!scope.equals(draft.scope) || !rightFamily.equals(draft.family) || draft.attempt == null) {
                continue;
            }
            if (left.contains(draft.sourceReturnId) && seen.add(draft.sourceReturnId)) {
                matches.add(draft.attempt);
            }
        }
        matches.sort(ATTEMPT_ORDER);
        Instant start = matches.isEmpty() ? input.evaluatedAt() : matches.get(0).decisionAt();
        occurrences(drafts, scope, anomaly, FAMILY_CORRELATION, matches, points, 0, points, policy.getCorrelationCap(),
                start, input.evaluatedAt(), true,
                leftFamily + " and " + rightFamily + " both occur on this return");
    }

    private List<Attempt> amountAnomalies(List<Attempt> subject, Instant start, Instant end) {
        List<Attempt> completed = subject.stream()
                .filter(attempt -> attempt.status() == BehaviourAttemptStatus.COMPLETED)
                .toList();
        List<Attempt> found = new ArrayList<>();
        for (Attempt candidate : subject) {
            if (!settledOrHeld(candidate) || !inRolling(candidate.decisionAt(), start, end)) {
                continue;
            }
            List<BigDecimal> priors = new ArrayList<>();
            for (Attempt prior : completed) {
                if (prior.returnId() != candidate.returnId() && earlier(prior, candidate)) {
                    priors.add(amount(prior));
                }
            }
            if (priors.size() < policy.getAmountPriorMinimum()) {
                continue;
            }
            BigDecimal threshold = median(priors).multiply(BigDecimal.valueOf(policy.getAmountMultiple()));
            if (amount(candidate).compareTo(threshold) >= 0) {
                found.add(candidate);
            }
        }
        return found;
    }

    private List<Attempt> splits(List<Attempt> subject) {
        List<Attempt> pieces = subject.stream()
                .filter(BehaviourMath::settledOrHeld)
                .filter(attempt -> {
                    BigDecimal value = amount(attempt);
                    return value.signum() > 0 && value.compareTo(policy.getSplitPieceBelow()) < 0;
                })
                .toList();
        Set<Long> consumed = new HashSet<>();
        List<Attempt> triggers = new ArrayList<>();
        for (Attempt candidate : pieces) {
            if (consumed.contains(candidate.returnId())) {
                continue;
            }
            Instant windowStart = candidate.decisionAt().minus(policy.getSplitDetectionMinutes(), ChronoUnit.MINUTES);
            List<Attempt> cluster = new ArrayList<>();
            BigDecimal sum = BigDecimal.ZERO;
            for (Attempt piece : pieces) {
                if (consumed.contains(piece.returnId())
                        || piece.decisionAt().isBefore(windowStart)
                        || piece.decisionAt().isAfter(candidate.decisionAt())) {
                    continue;
                }
                cluster.add(piece);
                sum = sum.add(amount(piece));
            }
            if (sum.compareTo(policy.getSplitSum()) >= 0) {
                triggers.add(candidate);
                for (Attempt piece : cluster) {
                    consumed.add(piece.returnId());
                }
            }
        }
        return triggers;
    }

    private List<Attempt> retries(List<Attempt> subject, Instant evaluatedAt, boolean byCustomer) {
        List<Attempt> denials = subject.stream()
                .filter(attempt -> attempt.status() == BehaviourAttemptStatus.DENIED)
                .toList();
        if (denials.isEmpty()) {
            return List.of();
        }
        Instant start = evaluatedAt.minus(policy.getRetryWindowDays(), ChronoUnit.DAYS);
        List<Attempt> occurrences = new ArrayList<>();
        for (Attempt attempt : subject) {
            if (!inRolling(attempt.decisionAt(), start, evaluatedAt)) {
                continue;
            }
            boolean follows = false;
            for (Attempt denial : denials) {
                if (denial.returnId() == attempt.returnId() || !earlier(denial, attempt)) {
                    continue;
                }
                if (attempt.decisionAt().isAfter(denial.decisionAt().plus(policy.getRetryWindowDays(), ChronoUnit.DAYS))) {
                    continue;
                }
                if (linked(denial, attempt, byCustomer)) {
                    follows = true;
                    break;
                }
            }
            if (follows) {
                occurrences.add(attempt);
            }
        }
        return occurrences;
    }

    private static boolean linked(Attempt denial, Attempt later, boolean byCustomer) {
        if (byCustomer) {
            return denial.customerId() != null && denial.customerId().equals(later.customerId());
        }
        return denial.customerId() == null && later.customerId() == null
                && denial.originalSaleId() != null
                && denial.originalSaleId().equals(later.originalSaleId());
    }

    private List<Attempt> skuRepeats(List<Attempt> ordered) {
        Set<String> seen = new HashSet<>();
        List<Attempt> repeats = new ArrayList<>();
        for (Attempt attempt : ordered) {
            boolean shares = attempt.skus().stream().anyMatch(sku -> present(sku) && seen.contains(sku));
            attempt.skus().stream().filter(BehaviourMath::present).forEach(seen::add);
            if (shares) {
                repeats.add(attempt);
            }
        }
        return repeats;
    }

    private static List<Attempt> afterAllowance(List<Attempt> ordered, int allowance) {
        if (ordered.size() <= allowance) {
            return List.of();
        }
        return List.copyOf(ordered.subList(allowance, ordered.size()));
    }

    private boolean openedWithin(Attempt attempt) {
        if (!attempt.openedOrUsed() || attempt.saleOccurredAt() == null || attempt.returnOccurredAt() == null) {
            return false;
        }
        if (attempt.returnOccurredAt().isBefore(attempt.saleOccurredAt())) {
            return false;
        }
        return Duration.between(attempt.saleOccurredAt(), attempt.returnOccurredAt())
                .compareTo(Duration.ofDays(policy.getShortWindowDays())) <= 0;
    }

    private static boolean divergentTender(Attempt attempt) {
        return attempt.saleTender() == TenderType.ORIGINAL_CARD
                && (attempt.refundTender() == TenderType.CASH || attempt.refundTender() == TenderType.STORE_CREDIT);
    }

    private static boolean settledOrHeld(Attempt attempt) {
        return attempt.status() == BehaviourAttemptStatus.COMPLETED
                || attempt.status() == BehaviourAttemptStatus.PENDING_MANAGER
                || attempt.status() == BehaviourAttemptStatus.CANDIDATE;
    }

    private static boolean inRolling(Instant at, Instant startInclusive, Instant endInclusive) {
        return !at.isBefore(startInclusive) && !at.isAfter(endInclusive);
    }

    private static boolean earlier(Attempt left, Attempt right) {
        int compared = left.decisionAt().compareTo(right.decisionAt());
        return compared < 0 || (compared == 0 && left.returnId() < right.returnId());
    }

    private static Attempt current(BehaviourInput input, List<Attempt> visible) {
        for (Attempt attempt : visible) {
            if (attempt.returnId() == input.currentReturnId()) {
                return attempt;
            }
        }
        return null;
    }

    private static List<Attempt> dedup(List<Attempt> attempts) {
        Map<Long, Attempt> byId = new LinkedHashMap<>();
        for (Attempt attempt : attempts) {
            byId.putIfAbsent(attempt.returnId(), attempt);
        }
        return List.copyOf(byId.values());
    }

    private static BigDecimal amount(Attempt attempt) {
        return attempt.amount() == null ? BigDecimal.ZERO : attempt.amount();
    }

    private static boolean present(String sku) {
        return sku != null && !sku.isBlank();
    }

    private static BigDecimal median(List<BigDecimal> values) {
        List<BigDecimal> sorted = new ArrayList<>(values);
        sorted.sort(Comparator.naturalOrder());
        int middle = sorted.size() / 2;
        if (sorted.size() % 2 == 1) {
            return RefundCalculator.money(sorted.get(middle));
        }
        return RefundCalculator.money(sorted.get(middle - 1).add(sorted.get(middle))
                .divide(new BigDecimal("2"), 2, RoundingMode.HALF_UP));
    }

    private void reduceFamilies(List<Draft> drafts) {
        Map<String, List<Draft>> families = new LinkedHashMap<>();
        for (Draft draft : drafts) {
            families.computeIfAbsent(draft.scope + "|" + draft.family, key -> new ArrayList<>()).add(draft);
        }
        for (List<Draft> family : families.values()) {
            reduce(family, family.get(0).familyCap, true);
        }
    }

    private static void reduceScope(List<Draft> drafts, String scope, int cap) {
        List<Draft> group = new ArrayList<>();
        for (Draft draft : drafts) {
            if (scope.equals(draft.scope)) {
                group.add(draft);
            }
        }
        reduce(group, cap, false);
    }

    private static void reduce(List<Draft> group, int cap, boolean fromAwarded) {
        if (group.isEmpty()) {
            return;
        }
        group.sort(EARLIEST_FIRST);
        if (fromAwarded) {
            for (Draft draft : group) {
                draft.includedPoints = draft.awardedPoints;
            }
        }
        int over = included(group) - Math.max(0, cap);
        for (int index = group.size() - 1; index >= 0 && over > 0; index--) {
            Draft draft = group.get(index);
            int cut = Math.min(draft.includedPoints, over);
            draft.includedPoints -= cut;
            over -= cut;
        }
    }

    private static int awarded(List<Draft> drafts, String scope) {
        int sum = 0;
        for (Draft draft : drafts) {
            if (scope.equals(draft.scope)) {
                sum += draft.awardedPoints;
            }
        }
        return sum;
    }

    private static int included(List<Draft> drafts, String scope) {
        int sum = 0;
        for (Draft draft : drafts) {
            if (scope.equals(draft.scope)) {
                sum += draft.includedPoints;
            }
        }
        return sum;
    }

    private static int included(List<Draft> drafts) {
        int sum = 0;
        for (Draft draft : drafts) {
            sum += draft.includedPoints;
        }
        return sum;
    }

    /**
     * Highest independent band, then one step when separate scopes agree.
     * Two elevated bands recommend a manager. Two manager-or-higher bands recommend
     * high-priority review. A single elevated transaction stays elevated: its cap is
     * below the manager threshold, and it is not added to a cumulative score.
     */
    private String recommend(String transactionBand, String customerBand, String employeeBand) {
        String highest = higher(transactionBand, higher(customerBand, employeeBand));
        if (countAtLeast(transactionBand, customerBand, employeeBand, rank(ELEVATED)) >= 2
                && rank(highest) == rank(ELEVATED)) {
            return MANAGER_APPROVAL_RECOMMENDED;
        }
        if (countAtLeast(transactionBand, customerBand, employeeBand, rank(MANAGER_APPROVAL_RECOMMENDED)) >= 2
                && rank(highest) == rank(MANAGER_APPROVAL_RECOMMENDED)) {
            return HIGH_PRIORITY_REVIEW;
        }
        return highest;
    }

    private static int countAtLeast(String transactionBand, String customerBand, String employeeBand, int minimum) {
        int count = 0;
        if (rank(transactionBand) >= minimum) {
            count++;
        }
        if (rank(customerBand) >= minimum) {
            count++;
        }
        if (rank(employeeBand) >= minimum) {
            count++;
        }
        return count;
    }

    private String band(int score) {
        if (score >= policy.getHighPriorityAt()) {
            return HIGH_PRIORITY_REVIEW;
        }
        if (score >= policy.getManagerAt()) {
            return MANAGER_APPROVAL_RECOMMENDED;
        }
        if (score >= policy.getElevatedAt()) {
            return ELEVATED;
        }
        return NORMAL;
    }

    private static String higher(String left, String right) {
        if (rank(left) == rank(right)) {
            if (left != null) {
                return left;
            }
            return right == null ? NORMAL : right;
        }
        return rank(left) > rank(right) ? left : right;
    }

    private static int rank(String band) {
        if (HIGH_PRIORITY_REVIEW.equals(band)) {
            return 3;
        }
        if (MANAGER_APPROVAL_RECOMMENDED.equals(band)) {
            return 2;
        }
        if (ELEVATED.equals(band)) {
            return 1;
        }
        return 0;
    }

    private static final Comparator<BehaviourContributionView> OUTPUT = Comparator
            .comparing(BehaviourContributionView::scope)
            .thenComparing(BehaviourContributionView::family)
            .thenComparing(BehaviourContributionView::anomalyId)
            .thenComparingInt(BehaviourContributionView::occurrenceIndex)
            .thenComparingLong(view -> view.sourceReturnId() == null ? Long.MIN_VALUE : view.sourceReturnId());

    private static final class Draft {
        private final String scope;
        private final String anomalyId;
        private final String family;
        private final Attempt attempt;
        private final Long sourceReturnId;
        private final int occurrenceIndex;
        private final int basePoints;
        private final int repetitionPoints;
        private final int interventionPoints;
        private final int awardedPoints;
        private final int occurrenceCap;
        private final int familyCap;
        private final int capOrder;
        private final Instant evidenceAt;
        private final Instant windowStart;
        private final Instant windowEnd;
        private final boolean windowEndInclusive;
        private final String detail;
        private int includedPoints;

        private Draft(String scope, String anomalyId, String family, Attempt attempt, int occurrenceIndex,
                      int basePoints, int repetitionPoints, int interventionPoints, int awardedPoints,
                      int occurrenceCap, int familyCap, int capOrder, Instant windowStart, Instant windowEnd,
                      boolean windowEndInclusive, String detail) {
            this.scope = scope;
            this.anomalyId = anomalyId;
            this.family = family;
            this.attempt = attempt;
            this.sourceReturnId = attempt == null ? null : attempt.returnId();
            this.occurrenceIndex = occurrenceIndex;
            this.basePoints = basePoints;
            this.repetitionPoints = repetitionPoints;
            this.interventionPoints = interventionPoints;
            this.awardedPoints = awardedPoints;
            this.includedPoints = awardedPoints;
            this.occurrenceCap = occurrenceCap;
            this.familyCap = familyCap;
            this.capOrder = capOrder;
            this.evidenceAt = attempt == null ? windowEnd : attempt.decisionAt();
            this.windowStart = windowStart;
            this.windowEnd = windowEnd;
            this.windowEndInclusive = windowEndInclusive;
            this.detail = detail == null ? "" : detail;
        }

        private BehaviourContributionView view() {
            String events = "";
            if (attempt != null && !attempt.activityEventIds().isEmpty()) {
                events = String.join(",", attempt.activityEventIds());
                if (events.length() > 1000) {
                    events = events.substring(0, 1000);
                }
            }
            String text = detail;
            if (text.length() > 512) {
                text = text.substring(0, 512);
            }
            return new BehaviourContributionView(scope, anomalyId, family, sourceReturnId, events, occurrenceIndex,
                    basePoints, repetitionPoints, interventionPoints, awardedPoints, includedPoints, occurrenceCap,
                    familyCap, windowStart, windowEnd, windowEndInclusive, text);
        }
    }
}
