package com.returna.oraclepossim.simulation;

import com.returna.oraclepossim.authorization.AuthorizationDecision;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Counts from one profile and one partition. Scores are not treated as probabilities. */
public final class DetectionMetrics {

    private DetectionMetrics() {
    }

    public static Summary summarize(List<ScenarioRun> runs) {
        Matrix transactions = Matrix.empty();
        Matrix scenarios = Matrix.empty();
        BigDecimal fraudSettled = BigDecimal.ZERO;
        BigDecimal fraudUnsettled = BigDecimal.ZERO;
        BigDecimal legitimateSettled = BigDecimal.ZERO;
        BigDecimal legitimateUnsettled = BigDecimal.ZERO;
        int ambiguousScored = 0;
        int ambiguousInterventions = 0;
        int legitimateInterventions = 0;
        int restrictions = 0;
        int grants = 0;
        int approvals = 0;
        int denials = 0;
        int blocked = 0;
        WorkloadCounter workload = new WorkloadCounter();
        List<Lag> lags = new ArrayList<>();
        Map<String, Rule> rules = new LinkedHashMap<>();
        for (ScenarioRun run : runs) {
            restrictions += run.restrictionStates().size();
            grants += run.grantsAccepted();
            approvals += run.managerApprovals();
            denials += run.managerDenials();
            blocked += run.managerBlocked();
            if (scenarioMatrix(run)) {
                scenarios = scenarios.plus(scenarioCell(run));
            }
            List<ReturnRecord> frauds = new ArrayList<>();
            for (ReturnRecord record : run.returns()) {
                if (labelled(run, record)) {
                    workload.add(record);
                }
                if (!record.scored() || record.quantityRejected() || record.blockedBeforeScore()) {
                    continue;
                }
                if (record.role() == GroundTruth.AMBIGUOUS && run.scenario().separable()) {
                    ambiguousScored++;
                    if (intervened(record)) {
                        ambiguousInterventions++;
                    }
                }
                if (!matrixReturn(run, record)) {
                    continue;
                }
                boolean intervention = intervened(record);
                transactions = transactions.plus(cell(record.role(), intervention));
                if (record.role() == GroundTruth.LEGITIMATE && intervention) {
                    legitimateInterventions++;
                }
                if (record.role() == GroundTruth.FRAUDULENT) {
                    frauds.add(record);
                    if (record.settled()) {
                        fraudSettled = fraudSettled.add(record.amount());
                    } else {
                        fraudUnsettled = fraudUnsettled.add(record.amount());
                    }
                } else if (record.settled()) {
                    legitimateSettled = legitimateSettled.add(record.amount());
                } else {
                    legitimateUnsettled = legitimateUnsettled.add(record.amount());
                }
                addRules(rules, record, intervention);
            }
            if (run.scenario().separable() && run.scenario().label() == GroundTruth.FRAUDULENT && !frauds.isEmpty()) {
                lags.add(lag(run, frauds));
            }
        }
        List<Rule> ruleList = new ArrayList<>(rules.values());
        ruleList.sort(Comparator.comparingInt(Rule::pointsOnFalsePositives).reversed()
                .thenComparing(Rule::anomaly));
        return new Summary(transactions, scenarios, money(fraudSettled), money(fraudUnsettled),
                money(legitimateSettled), money(legitimateUnsettled), ambiguousScored, ambiguousInterventions,
                legitimateInterventions, restrictions, grants, approvals, denials, blocked,
                workload.freeze(), List.copyOf(lags), List.copyOf(ruleList));
    }

    /**
     * Keeps a scored return only when every profile evaluated that same attempt.
     * Policy-dependent quantity rejections and pre-score blocks stay out of this comparison.
     */
    public static List<List<ScenarioRun>> aligned(List<List<ScenarioRun>> groups) {
        Set<String> shared = null;
        for (List<ScenarioRun> group : groups) {
            Set<String> scored = scoredKeys(group);
            if (shared == null) {
                shared = scored;
            } else {
                shared.retainAll(scored);
            }
        }
        Set<String> keys = shared == null ? Set.of() : shared;
        List<List<ScenarioRun>> aligned = new ArrayList<>();
        for (List<ScenarioRun> group : groups) {
            List<ScenarioRun> filtered = new ArrayList<>();
            for (ScenarioRun run : group) {
                List<ReturnRecord> kept = new ArrayList<>();
                for (ReturnRecord record : run.returns()) {
                    if (keys.contains(key(run, record))) {
                        kept.add(record);
                    }
                }
                filtered.add(new ScenarioRun(run.scenario(), run.profile(), run.behaviourVersion(), run.limits(),
                        kept, run.trace(), run.restrictionStates(), run.grantsAccepted(), run.managerApprovals(),
                        run.managerDenials(), run.managerBlocked()));
            }
            aligned.add(filtered);
        }
        return aligned;
    }

    private static Set<String> scoredKeys(List<ScenarioRun> runs) {
        Set<String> keys = new HashSet<>();
        for (ScenarioRun run : runs) {
            for (ReturnRecord record : run.returns()) {
                if (record.scored()) {
                    keys.add(key(run, record));
                }
            }
        }
        return keys;
    }

    private static String key(ScenarioRun run, ReturnRecord record) {
        return run.scenario().id() + "#" + record.returnId();
    }

    private static boolean labelled(ScenarioRun run, ReturnRecord record) {
        return run.scenario().separable()
                && (record.role() == GroundTruth.LEGITIMATE || record.role() == GroundTruth.FRAUDULENT);
    }

    public static boolean sameDecisions(ScenarioRun left, ScenarioRun right) {
        if (left.returns().size() != right.returns().size()) {
            return false;
        }
        for (int index = 0; index < left.returns().size(); index++) {
            ReturnRecord a = left.returns().get(index);
            ReturnRecord b = right.returns().get(index);
            if (a.unattended() != b.unattended() || a.settled() != b.settled()
                    || a.transactionScore() != b.transactionScore()
                    || a.employeeScore() != b.employeeScore()
                    || a.legacyScore() != b.legacyScore()
                    || !Objects.equals(a.customerScore(), b.customerScore())
                    || !Objects.equals(a.governingReason(), b.governingReason())
                    || !Objects.equals(a.legacyDecision(), b.legacyDecision())
                    || !Objects.equals(a.recommendation(), b.recommendation())) {
                return false;
            }
        }
        return true;
    }

    private static boolean scenarioMatrix(ScenarioRun run) {
        GroundTruth label = run.scenario().label();
        return run.scenario().separable()
                && (label == GroundTruth.LEGITIMATE || label == GroundTruth.FRAUDULENT);
    }

    private static Matrix scenarioCell(ScenarioRun run) {
        if (run.scenario().label() == GroundTruth.FRAUDULENT) {
            boolean detected = run.returns().stream()
                    .anyMatch(record -> record.scored() && record.role() == GroundTruth.FRAUDULENT && intervened(record));
            boolean any = run.returns().stream()
                    .anyMatch(record -> record.scored() && record.role() == GroundTruth.FRAUDULENT);
            if (!any) {
                return Matrix.empty();
            }
            return detected ? new Matrix(1, 0, 0, 0) : new Matrix(0, 0, 0, 1);
        }
        boolean intervention = run.returns().stream()
                .anyMatch(record -> matrixReturn(run, record) && record.role() == GroundTruth.LEGITIMATE && intervened(record));
        return intervention ? new Matrix(0, 1, 0, 0) : new Matrix(0, 0, 1, 0);
    }

    private static boolean matrixReturn(ScenarioRun run, ReturnRecord record) {
        return run.scenario().separable()
                && record.scored()
                && (record.role() == GroundTruth.LEGITIMATE || record.role() == GroundTruth.FRAUDULENT);
    }

    private static boolean intervened(ReturnRecord record) {
        return record.unattended() == AuthorizationDecision.MANAGER_REVIEW
                || record.unattended() == AuthorizationDecision.DENY;
    }

    private static Matrix cell(GroundTruth role, boolean intervention) {
        if (role == GroundTruth.FRAUDULENT) {
            return intervention ? new Matrix(1, 0, 0, 0) : new Matrix(0, 0, 0, 1);
        }
        return intervention ? new Matrix(0, 1, 0, 0) : new Matrix(0, 0, 1, 0);
    }

    private static Lag lag(ScenarioRun run, List<ReturnRecord> frauds) {
        ReturnRecord first = frauds.get(0);
        for (int index = 0; index < frauds.size(); index++) {
            if (intervened(frauds.get(index))) {
                return new Lag(run.scenario().id(), true, index + 1,
                        Duration.between(first.at(), frauds.get(index).at()),
                        settledBefore(frauds, index), frauds.get(index).amount());
            }
        }
        BigDecimal settled = BigDecimal.ZERO;
        for (ReturnRecord fraud : frauds) {
            if (fraud.settled()) {
                settled = settled.add(fraud.amount());
            }
        }
        return new Lag(run.scenario().id(), false, frauds.size(), null, money(settled), BigDecimal.ZERO);
    }

    private static BigDecimal settledBefore(List<ReturnRecord> frauds, int detectedIndex) {
        BigDecimal settled = BigDecimal.ZERO;
        for (int index = 0; index < detectedIndex; index++) {
            if (frauds.get(index).settled()) {
                settled = settled.add(frauds.get(index).amount());
            }
        }
        return money(settled);
    }

    private static void addRules(Map<String, Rule> rules, ReturnRecord record, boolean intervention) {
        if (record.contributions() == null || record.contributions().isBlank()) {
            return;
        }
        Map<String, Integer> points = new LinkedHashMap<>();
        for (String part : record.contributions().split(", ")) {
            String[] tokens = part.split(" ");
            if (tokens.length != 3) {
                continue;
            }
            points.merge(tokens[1], Integer.valueOf(tokens[2]), Integer::sum);
        }
        for (Map.Entry<String, Integer> entry : points.entrySet()) {
            Rule rule = rules.computeIfAbsent(entry.getKey(), Rule::new);
            int value = entry.getValue();
            if (record.role() == GroundTruth.FRAUDULENT && intervention) {
                rule.pointsOnTruePositives += value;
                rule.truePositives++;
            } else if (record.role() == GroundTruth.LEGITIMATE && intervention) {
                rule.pointsOnFalsePositives += value;
                rule.falsePositives++;
            } else if (record.role() == GroundTruth.FRAUDULENT) {
                rule.pointsOnMisses += value;
            } else {
                rule.pointsOnLegitimateApprovals += value;
            }
        }
    }

    private static BigDecimal money(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_UP);
    }

    public record Matrix(int truePositives, int falsePositives, int trueNegatives, int falseNegatives) {
        static Matrix empty() {
            return new Matrix(0, 0, 0, 0);
        }

        Matrix plus(Matrix other) {
            return new Matrix(
                    truePositives + other.truePositives,
                    falsePositives + other.falsePositives,
                    trueNegatives + other.trueNegatives,
                    falseNegatives + other.falseNegatives);
        }

        public String precision() {
            return ratio(truePositives, truePositives + falsePositives);
        }

        public String recall() {
            return ratio(truePositives, truePositives + falseNegatives);
        }

        public String falsePositiveRate() {
            return ratio(falsePositives, falsePositives + trueNegatives);
        }

        public String f1() {
            int precisionDen = truePositives + falsePositives;
            int recallDen = truePositives + falseNegatives;
            if (precisionDen == 0 || recallDen == 0 || truePositives == 0) {
                return truePositives == 0 && precisionDen + recallDen > 0 ? "0.0000" : "n/a";
            }
            double precision = truePositives / (double) precisionDen;
            double recall = truePositives / (double) recallDen;
            return String.format(java.util.Locale.ROOT, "%.4f", 2 * precision * recall / (precision + recall));
        }

        private static String ratio(int numerator, int denominator) {
            if (denominator == 0) {
                return "n/a";
            }
            return String.format(java.util.Locale.ROOT, "%.4f", numerator / (double) denominator);
        }
    }

    public record Lag(
            String scenarioId,
            boolean detected,
            int fraudReturnsUntilDetection,
            Duration elapsed,
            BigDecimal settledBefore,
            BigDecimal amountAtDetection
    ) {
    }

    public static final class Rule {
        private final String anomaly;
        private int pointsOnTruePositives;
        private int pointsOnFalsePositives;
        private int pointsOnMisses;
        private int pointsOnLegitimateApprovals;
        private int truePositives;
        private int falsePositives;

        Rule(String anomaly) {
            this.anomaly = anomaly;
        }

        public String anomaly() {
            return anomaly;
        }

        public int pointsOnTruePositives() {
            return pointsOnTruePositives;
        }

        public int pointsOnFalsePositives() {
            return pointsOnFalsePositives;
        }

        public int pointsOnMisses() {
            return pointsOnMisses;
        }

        public int pointsOnLegitimateApprovals() {
            return pointsOnLegitimateApprovals;
        }

        public int truePositives() {
            return truePositives;
        }

        public int falsePositives() {
            return falsePositives;
        }
    }

    public record Workload(
            int attempted,
            int evaluated,
            int quantityRejected,
            int blockedBeforeScore,
            int inFlight,
            int held,
            int denied,
            int unattendedApprovals,
            int managerApproved,
            int managerDenied,
            int managerBlocked,
            BigDecimal fraudAttempted,
            BigDecimal fraudEvaluated,
            BigDecimal fraudBlocked,
            BigDecimal fraudQuantityRejected,
            BigDecimal legitimateAttempted,
            BigDecimal legitimateBlocked
    ) {
    }

    private static final class WorkloadCounter {
        private int attempted;
        private int evaluated;
        private int quantityRejected;
        private int blockedBeforeScore;
        private int inFlight;
        private int held;
        private int denied;
        private int unattendedApprovals;
        private int managerApproved;
        private int managerDenied;
        private int managerBlocked;
        private BigDecimal fraudAttempted = BigDecimal.ZERO;
        private BigDecimal fraudEvaluated = BigDecimal.ZERO;
        private BigDecimal fraudBlocked = BigDecimal.ZERO;
        private BigDecimal fraudQuantityRejected = BigDecimal.ZERO;
        private BigDecimal legitimateAttempted = BigDecimal.ZERO;
        private BigDecimal legitimateBlocked = BigDecimal.ZERO;

        private void add(ReturnRecord record) {
            attempted++;
            boolean fraud = record.role() == GroundTruth.FRAUDULENT;
            if (fraud) {
                fraudAttempted = fraudAttempted.add(record.amount());
            } else {
                legitimateAttempted = legitimateAttempted.add(record.amount());
            }
            if (record.quantityRejected()) {
                quantityRejected++;
                if (fraud) {
                    fraudQuantityRejected = fraudQuantityRejected.add(record.amount());
                }
            }
            if (record.blockedBeforeScore()) {
                blockedBeforeScore++;
                if (fraud) {
                    fraudBlocked = fraudBlocked.add(record.amount());
                } else {
                    legitimateBlocked = legitimateBlocked.add(record.amount());
                }
            }
            if (record.inFlight()) {
                inFlight++;
            }
            if (!record.scored()) {
                return;
            }
            evaluated++;
            if (fraud) {
                fraudEvaluated = fraudEvaluated.add(record.amount());
            }
            if (record.unattended() == AuthorizationDecision.MANAGER_REVIEW) {
                held++;
            } else if (record.unattended() == AuthorizationDecision.DENY) {
                denied++;
            } else if (record.unattended() == AuthorizationDecision.APPROVE) {
                unattendedApprovals++;
            }
            if (record.managerApproved()) {
                managerApproved++;
            }
            if (record.managerDenied()) {
                managerDenied++;
            }
            if (record.managerBlocked()) {
                managerBlocked++;
            }
        }

        private Workload freeze() {
            return new Workload(attempted, evaluated, quantityRejected, blockedBeforeScore, inFlight, held, denied,
                    unattendedApprovals, managerApproved, managerDenied, managerBlocked,
                    money(fraudAttempted), money(fraudEvaluated), money(fraudBlocked), money(fraudQuantityRejected),
                    money(legitimateAttempted), money(legitimateBlocked));
        }
    }

    public record Summary(
            Matrix transactions,
            Matrix scenarios,
            BigDecimal fraudSettled,
            BigDecimal fraudUnsettled,
            BigDecimal legitimateSettled,
            BigDecimal legitimateUnsettled,
            int ambiguousScored,
            int ambiguousInterventions,
            int legitimateInterventions,
            int restrictions,
            int grants,
            int managerApprovals,
            int managerDenials,
            int managerBlocked,
            Workload workload,
            List<Lag> lags,
            List<Rule> rules
    ) {
    }
}
