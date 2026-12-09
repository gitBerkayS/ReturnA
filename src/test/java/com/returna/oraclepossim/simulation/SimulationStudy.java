package com.returna.oraclepossim.simulation;

import com.returna.oraclepossim.authorization.AuthorizationDecision;
import com.returna.oraclepossim.service.behaviour.BehaviourPolicy;
import com.returna.oraclepossim.simulation.CandidatePolicy.Tuned;
import com.returna.oraclepossim.simulation.DetectionMetrics.Lag;
import com.returna.oraclepossim.simulation.DetectionMetrics.Matrix;
import com.returna.oraclepossim.simulation.DetectionMetrics.Rule;
import com.returna.oraclepossim.simulation.DetectionMetrics.Summary;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Runs the catalogue. The numbers in {@link #report()} are the run that just happened.
 * They are synthetic labels on simulated activity, not a production fraud rate.
 */
public final class SimulationStudy {

    private SimulationStudy() {
    }

    public static String report() {
        List<Scenario> scenarios = ScenarioCatalog.scenarios();
        Map<PolicyProfile, List<ScenarioRun>> runs = new EnumMap<>(PolicyProfile.class);
        for (PolicyProfile profile : PolicyProfile.values()) {
            runs.put(profile, runAll(scenarios, profile, new BehaviourPolicy(), Limits.defaults()));
        }
        StringBuilder out = new StringBuilder();
        out.append("# RETURNA fraud simulation\n\n");
        out.append("Synthetic labels on activity the return API can represent. ");
        out.append("A score is not a probability of fraud. A manager approval is not a legitimacy label. ");
        out.append("These figures are not a measured production fraud rate.\n\n");
        out.append("Run `./mvnw -Dtest=SimulationHarnessTest,SimulationStudyTest test` with JDK 21. ");
        out.append("The harness calls `BehaviourMath`, `ReturnaPolicy`, `RefundDecisionEngine`, ");
        out.append("`RestrictionPolicyEngine`, `RestrictionDisposition`, `AuthorizationOverride`, ");
        out.append("`ExposureMath`, and `ExposureWindows`. It does not open a database. ");
        out.append("Shadow scores are recorded after the return reaches a terminal status. ");
        out.append("An active restriction refuses a later attempt before that attempt is scored.\n\n");
        out.append("Clock zone is UTC. Production's v1 cashier-day count uses the JVM zone with the same window function.\n\n");
        catalogue(out, scenarios);
        out.append("## Policy comparison\n\n");
        out.append("Legacy profiles call `returna-policy-v1` and then `RefundDecisionEngine` with behaviour in shadow. ");
        out.append("`LEGACY_TRANSACTION` and `CUMULATIVE_BEHAVIOUR` pass no exposure breach into that engine. ");
        out.append("That is a baseline. The application still enforces both ceilings on every real completion.\n\n");
        out.append("Transaction metrics use separable legitimate and fraudulent returns only. ");
        out.append("Ambiguous, operational, and the indistinguishable L9/S10 pair are excluded. ");
        out.append("A hold or a deny is an intervention. Settlement after a manager approval is not prevented loss.\n\n");
        for (Partition partition : Partition.values()) {
            out.append("### ").append(partition).append("\n\n");
            comparisonTable(out, runs, partition);
            out.append("\n");
        }
        workload(out, runs);
        PolicyProfile combined = PolicyProfile.BEHAVIOUR_AND_EXPOSURE;
        Summary calibration = DetectionMetrics.summarize(filter(runs.get(combined), Partition.CALIBRATION));
        out.append("## Combined policy on calibration\n\n");
        detail(out, calibration);
        outcomes(out, "Behaviour and exposure, returns that are fraudulent or not approved",
                filter(runs.get(PolicyProfile.BEHAVIOUR_AND_EXPOSURE), Partition.CALIBRATION));
        outcomes(out, "Current shadow defaults, returns that are fraudulent or not approved",
                filter(runs.get(PolicyProfile.CURRENT_SHADOW), Partition.CALIBRATION));
        interactions(out);
        prevalence(out, calibration);
        out.append("## Sensitivity\n\n");
        out.append("One control changes at a time. The other numbers stay on `returna-behaviour-v1.1` and the 1000/2000 ceilings. ");
        out.append("The population is the calibration partition under behaviour plus exposure, restrictions off. ");
        out.append("Ambiguous interventions are counted because a separable false-positive rate can hide them.\n\n");
        sensitivity(out, scenarios);
        Tuned tuned = CandidatePolicy.recommended();
        out.append("## Candidate\n\n");
        out.append(tuned.name()).append(". ").append(tuned.rationale()).append("\n\n");
        out.append("This candidate is not written to `application.properties`.\n\n");
        Summary candidateCalibration = DetectionMetrics.summarize(runAll(
                scenarios.stream().filter(scenario -> scenario.partition() == Partition.CALIBRATION).toList(),
                combined, tuned.policy(), tuned.limits()));
        Summary candidateHeldOut = DetectionMetrics.summarize(runAll(
                scenarios.stream().filter(scenario -> scenario.partition() == Partition.HELD_OUT).toList(),
                combined, tuned.policy(), tuned.limits()));
        Summary heldOut = DetectionMetrics.summarize(filter(runs.get(combined), Partition.HELD_OUT));
        out.append("| Set | Transaction matrix | Precision | Recall | FPR | F1 | Fraud settled | Fraud unsettled | Legitimate unsettled |\n");
        out.append("| --- | --- | --- | --- | --- | --- | --- | --- | --- |\n");
        row(out, "Calibration, enforced defaults", calibration);
        row(out, "Calibration, tender base 20", candidateCalibration);
        row(out, "Held-out, enforced defaults", heldOut);
        row(out, "Held-out, tender base 20", candidateHeldOut);
        out.append("\n## Held-out scenarios\n\n");
        for (Scenario scenario : scenarios) {
            if (scenario.partition() != Partition.HELD_OUT) {
                continue;
            }
            out.append("- **").append(scenario.id()).append("** ").append(scenario.title());
            out.append(" (").append(scenario.label()).append(", separable ").append(scenario.separable()).append("). ");
            out.append(scenario.operations()).append("\n");
        }
        out.append("\n## Indistinguishable pair\n\n");
        twins(out, runs);
        out.append("\n## Tender validation\n\n");
        tenderValidation(out);
        out.append("\n## Gaps the records cannot close\n\n");
        out.append("- Blind returns, price overrides, drawer and till events, and a second tender token are not in the API.\n");
        out.append("- L9 and S10 are the same baskets with different narratives. Exposure holds both or neither.\n");
        out.append("- G1 repeats one SKU across customers. Nothing links those customers.\n");
        out.append("- Denied and held returns are invisible to v1. Pending returns are visible to the behavioural scorer.\n");
        out.append("- A grant or a manager approval is an operational act. It is not used as a fraud label.\n");
        return out.toString();
    }

    static List<Integer> sample(int population, int take, long seed) {
        List<Integer> ids = new ArrayList<>();
        for (int index = 0; index < population; index++) {
            ids.add(index);
        }
        Collections.shuffle(ids, new Random(seed));
        return List.copyOf(ids.subList(0, Math.min(take, population)));
    }

    public static List<ScenarioRun> runAll(List<Scenario> scenarios, PolicyProfile profile, BehaviourPolicy policy, Limits limits) {
        List<ScenarioRun> runs = new ArrayList<>();
        for (Scenario scenario : scenarios) {
            runs.add(SimulationHarness.run(scenario, profile, policy, limits));
        }
        return runs;
    }

    private static void catalogue(StringBuilder out, List<Scenario> scenarios) {
        out.append("## Catalogue\n\n");
        out.append("| Id | Family | Partition | Label | Separable | What the records show |\n");
        out.append("| --- | --- | --- | --- | --- | --- |\n");
        for (Scenario scenario : scenarios) {
            out.append("| ").append(scenario.id());
            out.append(" | ").append(scenario.family());
            out.append(" | ").append(scenario.partition());
            out.append(" | ").append(scenario.label());
            out.append(" | ").append(scenario.separable());
            out.append(" | ").append(scenario.evidence()).append(" |\n");
        }
        out.append("\n");
    }

    private static void comparisonTable(StringBuilder out, Map<PolicyProfile, List<ScenarioRun>> runs, Partition partition) {
        out.append("Restriction rows and grants count every scenario in the partition, including operational scripts. ");
        out.append("They are not a count of confirmed fraud.\n\n");
        out.append("| Profile | TP | FP | TN | FN | Precision | Recall | FPR | F1 | Fraud settled | Fraud unsettled | Legitimate unsettled | Legitimate interventions | Restriction rows | Grants | Evaluated | Fraud evaluated | Quantity rejected | Blocked before score |\n");
        out.append("| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |\n");
        for (PolicyProfile profile : PolicyProfile.values()) {
            Summary summary = DetectionMetrics.summarize(filter(runs.get(profile), partition));
            Matrix matrix = summary.transactions();
            out.append("| ").append(profile);
            out.append(" | ").append(matrix.truePositives());
            out.append(" | ").append(matrix.falsePositives());
            out.append(" | ").append(matrix.trueNegatives());
            out.append(" | ").append(matrix.falseNegatives());
            out.append(" | ").append(matrix.precision());
            out.append(" | ").append(matrix.recall());
            out.append(" | ").append(matrix.falsePositiveRate());
            out.append(" | ").append(matrix.f1());
            out.append(" | ").append(summary.fraudSettled());
            out.append(" | ").append(summary.fraudUnsettled());
            out.append(" | ").append(summary.legitimateUnsettled());
            out.append(" | ").append(summary.legitimateInterventions());
            out.append(" | ").append(summary.restrictions());
            out.append(" | ").append(summary.grants());
            out.append(" | ").append(summary.workload().evaluated());
            out.append(" | ").append(summary.workload().fraudEvaluated());
            out.append(" | ").append(summary.workload().quantityRejected());
            out.append(" | ").append(summary.workload().blockedBeforeScore());
            out.append(" |\n");
        }
    }

    private static void workload(StringBuilder out, Map<PolicyProfile, List<ScenarioRun>> runs) {
        out.append("## Workload\n\n");
        out.append("The scripted attempts are the same in every profile. ");
        out.append("A quantity rejection or a pre-score block is not an evaluated return, so it is not a true positive, ");
        out.append("a false positive, a true negative, or a false negative. ");
        out.append("Fraud settled plus fraud unsettled is the evaluated labelled-fraud amount, not the attempted amount. ");
        out.append("The common evaluated set keeps a return only when every listed profile scored it.\n\n");
        out.append("| Profile | Attempted | Evaluated | Held | Denied | Quantity rejected | Blocked before score | Fraud attempted | Fraud evaluated | Fraud blocked | Fraud quantity rejected | Legitimate blocked |\n");
        out.append("| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |\n");
        List<List<ScenarioRun>> calibrationGroups = new ArrayList<>();
        for (PolicyProfile profile : PolicyProfile.values()) {
            List<ScenarioRun> calibration = filter(runs.get(profile), Partition.CALIBRATION);
            calibrationGroups.add(calibration);
            DetectionMetrics.Workload load = DetectionMetrics.summarize(calibration).workload();
            out.append("| ").append(profile);
            out.append(" | ").append(load.attempted());
            out.append(" | ").append(load.evaluated());
            out.append(" | ").append(load.held());
            out.append(" | ").append(load.denied());
            out.append(" | ").append(load.quantityRejected());
            out.append(" | ").append(load.blockedBeforeScore());
            out.append(" | ").append(load.fraudAttempted());
            out.append(" | ").append(load.fraudEvaluated());
            out.append(" | ").append(load.fraudBlocked());
            out.append(" | ").append(load.fraudQuantityRejected());
            out.append(" | ").append(load.legitimateBlocked());
            out.append(" |\n");
        }
        out.append("\n### Common evaluated set, calibration, every profile\n\n");
        alignedTable(out, calibrationGroups);
        out.append("\n### Common evaluated set, calibration, restrictions excluded\n\n");
        out.append("This drops the profile that refuses later attempts before scoring. ");
        out.append("The remaining difference is a retry that exists only after a denial releases the sale.\n\n");
        List<List<ScenarioRun>> withoutRestrictions = new ArrayList<>();
        for (PolicyProfile profile : PolicyProfile.values()) {
            if (profile != PolicyProfile.RESTRICTIONS) {
                withoutRestrictions.add(filter(runs.get(profile), Partition.CALIBRATION));
            }
        }
        alignedTable(out, withoutRestrictions);
        out.append("\n");
    }

    private static void alignedTable(StringBuilder out, List<List<ScenarioRun>> groups) {
        List<List<ScenarioRun>> aligned = DetectionMetrics.aligned(groups);
        out.append("| Profile | TP | FP | TN | FN | Precision | Recall | FPR | F1 | Evaluated fraud amount |\n");
        out.append("| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |\n");
        for (List<ScenarioRun> group : aligned) {
            Summary summary = DetectionMetrics.summarize(group);
            Matrix matrix = summary.transactions();
            out.append("| ").append(group.get(0).profile());
            out.append(" | ").append(matrix.truePositives());
            out.append(" | ").append(matrix.falsePositives());
            out.append(" | ").append(matrix.trueNegatives());
            out.append(" | ").append(matrix.falseNegatives());
            out.append(" | ").append(matrix.precision());
            out.append(" | ").append(matrix.recall());
            out.append(" | ").append(matrix.falsePositiveRate());
            out.append(" | ").append(matrix.f1());
            out.append(" | ").append(summary.workload().fraudEvaluated());
            out.append(" |\n");
        }
    }

    private static void tenderValidation(StringBuilder out) {
        List<Scenario> scenarios = TenderValidationCatalog.scenarios();
        BehaviourPolicy shipped = new BehaviourPolicy();
        BehaviourPolicy candidate = new BehaviourPolicy();
        candidate.setTenderBase(20);
        out.append("These sequences are not part of the calibration catalogue and were not used to choose the candidate. ");
        out.append("A pair with `separable=false` is two narratives over records the scorer cannot tell apart. ");
        out.append("Those pairs are left out of the matrix. Scores are not probabilities, and this is not a production fraud rate.\n\n");
        out.append("| Id | Label | Separable | Tender base 12 | Tender base 20 |\n");
        out.append("| --- | --- | --- | --- | --- |\n");
        List<ScenarioRun> shippedRuns = new ArrayList<>();
        List<ScenarioRun> candidateRuns = new ArrayList<>();
        for (Scenario scenario : scenarios) {
            ScenarioRun base = SimulationHarness.run(scenario, PolicyProfile.BEHAVIOUR_AND_EXPOSURE, shipped, Limits.defaults());
            ScenarioRun raised = SimulationHarness.run(scenario, PolicyProfile.BEHAVIOUR_AND_EXPOSURE, candidate, Limits.defaults());
            shippedRuns.add(base);
            candidateRuns.add(raised);
            out.append("| ").append(scenario.id());
            out.append(" | ").append(scenario.label());
            out.append(" | ").append(scenario.separable());
            out.append(" | ").append(brief(base));
            out.append(" | ").append(brief(raised));
            out.append(" |\n");
        }
        Summary shippedSummary = DetectionMetrics.summarize(shippedRuns);
        Summary candidateSummary = DetectionMetrics.summarize(candidateRuns);
        out.append("\nSeparable validation matrix, behaviour and exposure, restrictions off.\n\n");
        out.append("| Policy | TP | FP | TN | FN | Precision | Recall | FPR | F1 | Fraud settled | Fraud unsettled | Legitimate unsettled |\n");
        out.append("| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |\n");
        validationRow(out, "Tender base 12", shippedSummary);
        validationRow(out, "Tender base 20", candidateSummary);
        out.append("\n");
    }

    private static void validationRow(StringBuilder out, String name, Summary summary) {
        Matrix matrix = summary.transactions();
        out.append("| ").append(name);
        out.append(" | ").append(matrix.truePositives());
        out.append(" | ").append(matrix.falsePositives());
        out.append(" | ").append(matrix.trueNegatives());
        out.append(" | ").append(matrix.falseNegatives());
        out.append(" | ").append(matrix.precision());
        out.append(" | ").append(matrix.recall());
        out.append(" | ").append(matrix.falsePositiveRate());
        out.append(" | ").append(matrix.f1());
        out.append(" | ").append(summary.fraudSettled());
        out.append(" | ").append(summary.fraudUnsettled());
        out.append(" | ").append(summary.legitimateUnsettled());
        out.append(" |\n");
    }

    private static String brief(ScenarioRun run) {
        StringBuilder line = new StringBuilder();
        for (ReturnRecord record : run.returns()) {
            if (line.length() > 0) {
                line.append("; ");
            }
            if (record.blockedBeforeScore()) {
                line.append("blocked");
            } else if (record.quantityRejected()) {
                line.append("quantity");
            } else if (!record.scored()) {
                line.append("not-scored");
            } else {
                line.append(record.unattended());
                line.append(record.settled() ? "/settled" : "/unsettled");
                line.append(" employee ").append(record.employeeScore());
                if (record.customerScore() != null) {
                    line.append(" customer ").append(record.customerScore());
                }
                if (record.managerApproved()) {
                    line.append(" manager-approved");
                }
                if (record.managerDenied()) {
                    line.append(" manager-denied");
                }
            }
        }
        return line.toString();
    }

    private static void detail(StringBuilder out, Summary summary) {
        Matrix transactions = summary.transactions();
        Matrix scenarios = summary.scenarios();
        out.append("Transaction matrix TP ").append(transactions.truePositives());
        out.append(" FP ").append(transactions.falsePositives());
        out.append(" TN ").append(transactions.trueNegatives());
        out.append(" FN ").append(transactions.falseNegatives());
        out.append(". Scenario matrix TP ").append(scenarios.truePositives());
        out.append(" FP ").append(scenarios.falsePositives());
        out.append(" TN ").append(scenarios.trueNegatives());
        out.append(" FN ").append(scenarios.falseNegatives()).append(".\n\n");
        out.append("Ambiguous scored returns ").append(summary.ambiguousScored());
        out.append(", of which ").append(summary.ambiguousInterventions()).append(" were held or denied. ");
        out.append("Manager approvals ").append(summary.managerApprovals());
        out.append(", denials ").append(summary.managerDenials());
        out.append(", blocked ").append(summary.managerBlocked());
        out.append(". Those counts include operational scripts in the calibration partition.\n\n");
        out.append("| Scenario | Detected | Fraud returns through detection | Elapsed | Settled before | Amount at detection |\n");
        out.append("| --- | --- | --- | --- | --- | --- |\n");
        for (Lag lag : summary.lags()) {
            out.append("| ").append(lag.scenarioId());
            out.append(" | ").append(lag.detected());
            out.append(" | ").append(lag.fraudReturnsUntilDetection());
            out.append(" | ").append(lag.elapsed() == null ? "not detected" : lag.elapsed());
            out.append(" | ").append(lag.settledBefore());
            out.append(" | ").append(lag.amountAtDetection());
            out.append(" |\n");
        }
        out.append("\n| Anomaly | Points on true positives | Points on false positives | Points on misses | Points on approved legitimate | TP returns | FP returns |\n");
        out.append("| --- | --- | --- | --- | --- | --- | --- |\n");
        for (Rule rule : summary.rules()) {
            out.append("| ").append(rule.anomaly());
            out.append(" | ").append(rule.pointsOnTruePositives());
            out.append(" | ").append(rule.pointsOnFalsePositives());
            out.append(" | ").append(rule.pointsOnMisses());
            out.append(" | ").append(rule.pointsOnLegitimateApprovals());
            out.append(" | ").append(rule.truePositives());
            out.append(" | ").append(rule.falsePositives());
            out.append(" |\n");
        }
        out.append("\n");
    }

    private static void outcomes(StringBuilder out, String title, List<ScenarioRun> runs) {
        out.append("### ").append(title).append("\n\n");
        out.append("| Scenario | Role | Amount | Decision | Settled | Customer | Employee | Transaction | Legacy |\n");
        out.append("| --- | --- | --- | --- | --- | --- | --- | --- | --- |\n");
        for (ScenarioRun run : runs) {
            for (ReturnRecord record : run.returns()) {
                if (!record.scored()) {
                    continue;
                }
                boolean fraud = record.role() == GroundTruth.FRAUDULENT;
                boolean intervened = record.unattended() == AuthorizationDecision.MANAGER_REVIEW
                        || record.unattended() == AuthorizationDecision.DENY;
                if (!fraud && !intervened) {
                    continue;
                }
                out.append("| ").append(run.scenario().id());
                out.append(" | ").append(record.role());
                out.append(" | ").append(record.amount());
                out.append(" | ").append(record.unattended());
                out.append(" | ").append(record.settled());
                out.append(" | ").append(record.customerScore() == null ? "" : record.customerScore());
                out.append(" | ").append(record.employeeScore());
                out.append(" | ").append(record.transactionScore());
                out.append(" | ").append(record.legacyScore()).append("/").append(record.legacyDecision());
                out.append(" |\n");
            }
        }
        out.append("\n");
    }

    private static void interactions(StringBuilder out) {
        BehaviourPolicy longer = new BehaviourPolicy();
        longer.setHistoryWindowDays(180);
        ScenarioRun cadence = SimulationHarness.run(ScenarioCatalog.byId("H2"),
                PolicyProfile.BEHAVIOUR_AND_EXPOSURE, longer, Limits.defaults());
        ReturnRecord last = cadence.returns().get(cadence.returns().size() - 1);
        out.append("H2 with a 180-day history window, last return customer score ")
                .append(last.customerScore())
                .append(", decision ").append(last.unattended())
                .append(", settled ").append(last.settled())
                .append(". The same return at 90 days is in the held-out table.\n\n");
        BehaviourPolicy tender = new BehaviourPolicy();
        tender.setTenderBase(20);
        out.append("Tender base 20 on the single-divergence cases:");
        for (String id : List.of("L6", "A2", "S5C")) {
            ScenarioRun run = SimulationHarness.run(ScenarioCatalog.byId(id),
                    PolicyProfile.BEHAVIOUR_AND_EXPOSURE, tender, Limits.defaults());
            out.append(" ").append(id);
            for (ReturnRecord record : run.returns()) {
                if (!record.scored()) {
                    continue;
                }
                out.append(" ").append(record.unattended()).append("/employee ").append(record.employeeScore());
            }
            out.append(".");
        }
        out.append("\n\n");
    }

    private static void prevalence(StringBuilder out, Summary summary) {
        Matrix matrix = summary.transactions();
        int positives = matrix.truePositives() + matrix.falseNegatives();
        int negatives = matrix.falsePositives() + matrix.trueNegatives();
        out.append("Extrapolated precision if the measured true-positive rate and false-positive rate were applied to a store ");
        out.append("with a different share of fraudulent returns. This is not a sample of real stores, and it is not a production detection rate.\n\n");
        out.append("| Assumed fraud share | Extrapolated precision |\n| --- | --- |\n");
        if (positives == 0 || negatives == 0) {
            out.append("| n/a | n/a |\n\n");
            return;
        }
        double truePositiveRate = matrix.truePositives() / (double) positives;
        double falsePositiveRate = matrix.falsePositives() / (double) negatives;
        for (String share : new String[]{"0.005", "0.01", "0.02", "0.05"}) {
            double prevalence = Double.parseDouble(share);
            double expectedTrue = truePositiveRate * prevalence;
            double expectedFalse = falsePositiveRate * (1 - prevalence);
            String precision = expectedTrue + expectedFalse == 0
                    ? "n/a"
                    : String.format(java.util.Locale.ROOT, "%.4f", expectedTrue / (expectedTrue + expectedFalse));
            out.append("| ").append(share).append(" | ").append(precision).append(" |\n");
        }
        out.append("\n");
    }

    private static void sensitivity(StringBuilder out, List<Scenario> scenarios) {
        List<Scenario> calibration = scenarios.stream()
                .filter(scenario -> scenario.partition() == Partition.CALIBRATION)
                .toList();
        out.append("| Control | Value | TP | FP | FN | Recall | FPR | Fraud settled | Fraud unsettled | Legitimate unsettled | Ambiguous interventions |\n");
        out.append("| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |\n");
        for (Variant variant : variants()) {
            Summary summary = DetectionMetrics.summarize(runAll(
                    calibration, PolicyProfile.BEHAVIOUR_AND_EXPOSURE, variant.policy(), variant.limits()));
            Matrix matrix = summary.transactions();
            out.append("| ").append(variant.control());
            out.append(" | ").append(variant.value());
            out.append(" | ").append(matrix.truePositives());
            out.append(" | ").append(matrix.falsePositives());
            out.append(" | ").append(matrix.falseNegatives());
            out.append(" | ").append(matrix.recall());
            out.append(" | ").append(matrix.falsePositiveRate());
            out.append(" | ").append(summary.fraudSettled());
            out.append(" | ").append(summary.fraudUnsettled());
            out.append(" | ").append(summary.legitimateUnsettled());
            out.append(" | ").append(summary.ambiguousInterventions());
            out.append(" |\n");
        }
        out.append("\n");
    }

    private static void row(StringBuilder out, String name, Summary summary) {
        Matrix matrix = summary.transactions();
        out.append("| ").append(name);
        out.append(" | ").append(matrix.truePositives()).append("/").append(matrix.falsePositives());
        out.append("/").append(matrix.trueNegatives()).append("/").append(matrix.falseNegatives());
        out.append(" | ").append(matrix.precision());
        out.append(" | ").append(matrix.recall());
        out.append(" | ").append(matrix.falsePositiveRate());
        out.append(" | ").append(matrix.f1());
        out.append(" | ").append(summary.fraudSettled());
        out.append(" | ").append(summary.fraudUnsettled());
        out.append(" | ").append(summary.legitimateUnsettled());
        out.append(" |\n");
    }

    private static void twins(StringBuilder out, Map<PolicyProfile, List<ScenarioRun>> runs) {
        for (PolicyProfile profile : PolicyProfile.values()) {
            ScenarioRun legitimate = find(runs.get(profile), "L9");
            ScenarioRun fraud = find(runs.get(profile), "S10");
            boolean same = DetectionMetrics.sameDecisions(legitimate, fraud);
            out.append(profile).append(same ? " matches" : " DIFFERS").append(".");
            out.append(" Outcomes:");
            for (ReturnRecord record : legitimate.returns()) {
                out.append(" ").append(record.unattended());
                out.append(record.settled() ? "/settled" : "/unsettled");
            }
            out.append("\n");
        }
    }

    private static ScenarioRun find(List<ScenarioRun> runs, String id) {
        return runs.stream().filter(run -> run.scenario().id().equals(id)).findFirst().orElseThrow();
    }

    private static List<ScenarioRun> filter(List<ScenarioRun> runs, Partition partition) {
        return runs.stream().filter(run -> run.scenario().partition() == partition).toList();
    }

    private static List<Variant> variants() {
        List<Variant> variants = new ArrayList<>();
        sweep(variants, "txHighValue", new int[]{4, 8, 15}, (policy, value) -> policy.setTxHighValue(value));
        sweep(variants, "txShortWindow", new int[]{4, 8, 25}, (policy, value) -> policy.setTxShortWindow(value));
        sweep(variants, "frequentIncrement", new int[]{3, 6, 12}, (policy, value) -> policy.setFrequentIncrement(value));
        sweep(variants, "frequentAllowance", new int[]{1, 2, 3}, (policy, value) -> policy.setFrequentAllowance(value));
        sweep(variants, "historyWindowDays", new int[]{30, 90, 180}, (policy, value) -> policy.setHistoryWindowDays(value));
        sweep(variants, "skuIncrement", new int[]{3, 6, 12}, (policy, value) -> policy.setSkuIncrement(value));
        sweep(variants, "splitBase", new int[]{12, 24, 40}, (policy, value) -> policy.setSplitBase(value));
        sweep(variants, "tenderBase", new int[]{6, 12, 20}, (policy, value) -> policy.setTenderBase(value));
        sweep(variants, "tenderWindowDays", new int[]{3, 7, 14}, (policy, value) -> policy.setTenderWindowDays(value));
        sweep(variants, "historyCap", new int[]{25, 40, 60}, (policy, value) -> policy.setHistoryCap(value));
        sweep(variants, "velocityAllowance", new int[]{2, 4, 8}, (policy, value) -> policy.setVelocityAllowance(value));
        sweep(variants, "correlationHistoryValue", new int[]{0, 10, 16}, (policy, value) -> policy.setCorrelationHistoryValue(value));
        variants.add(thresholds("15/30/55", 15, 30, 55));
        variants.add(thresholds("20/40/70", 20, 40, 70));
        variants.add(thresholds("25/50/80", 25, 50, 80));
        variants.add(ceilings("customer 600 / employee 2000", "600.00", "2000.00"));
        variants.add(ceilings("customer 1000 / employee 2000", "1000.00", "2000.00"));
        variants.add(ceilings("customer 2000 / employee 2000", "2000.00", "2000.00"));
        variants.add(ceilings("customer 1000 / employee 1000", "1000.00", "1000.00"));
        variants.add(ceilings("customer 1000 / employee 4000", "1000.00", "4000.00"));
        return variants;
    }

    private static void sweep(List<Variant> variants, String control, int[] values, IntSetter setter) {
        for (int value : values) {
            BehaviourPolicy policy = new BehaviourPolicy();
            setter.set(policy, value);
            variants.add(new Variant(control, Integer.toString(value), policy, Limits.defaults()));
        }
    }

    private static Variant thresholds(String value, int elevated, int manager, int high) {
        BehaviourPolicy policy = new BehaviourPolicy();
        policy.setElevatedAt(elevated);
        policy.setManagerAt(manager);
        policy.setHighPriorityAt(high);
        return new Variant("thresholds", value, policy, Limits.defaults());
    }

    private static Variant ceilings(String value, String customer, String employee) {
        return new Variant("ceilings", value, new BehaviourPolicy(),
                Limits.defaults().withCeilings(new BigDecimal(customer), new BigDecimal(employee)));
    }

    private interface IntSetter {
        void set(BehaviourPolicy policy, int value);
    }

    private record Variant(String control, String value, BehaviourPolicy policy, Limits limits) {
    }
}
