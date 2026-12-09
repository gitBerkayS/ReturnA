package com.returna.oraclepossim.simulation;

import com.returna.oraclepossim.authorization.AuthorizationDecision;
import com.returna.oraclepossim.model.restriction.RestrictionScope;
import com.returna.oraclepossim.service.behaviour.BehaviourPolicy;
import com.returna.oraclepossim.simulation.DetectionMetrics.Matrix;
import com.returna.oraclepossim.simulation.DetectionMetrics.Summary;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SimulationHarnessTest {

    private static final Instant T0 = Instant.parse("2026-06-01T15:00:00Z");

    @Test
    void harnessKeepsNoDatabaseAndNoMutableFields() {
        assertEquals(0, java.util.Arrays.stream(SimulationHarness.class.getDeclaredFields())
                .filter(field -> !java.lang.reflect.Modifier.isStatic(field.getModifiers()))
                .count());
        String source = SimulationHarness.class.getName();
        assertFalse(source.contains("Repository"));
    }

    @Test
    void runsAreReproducibleAndIsolated() {
        Scenario first = ScenarioCatalog.byId("S1");
        Scenario quiet = ScenarioCatalog.byId("L1");
        PolicyProfile profile = PolicyProfile.BEHAVIOUR_AND_EXPOSURE;
        ScenarioRun once = run(first, profile);
        ScenarioRun twice = run(first, profile);
        assertEquals(once, twice);
        ScenarioRun before = run(quiet, profile);
        run(first, profile);
        assertEquals(before, run(quiet, profile));
    }

    @Test
    void eachFamilyStaysInOnePartition() {
        var families = new java.util.HashMap<String, Set<Partition>>();
        for (Scenario scenario : ScenarioCatalog.scenarios()) {
            families.computeIfAbsent(scenario.family(), key -> new HashSet<>()).add(scenario.partition());
        }
        for (var entry : families.entrySet()) {
            assertEquals(1, entry.getValue().size(), entry.getKey());
        }
    }

    @Test
    void indistinguishableTwinsMatchOnEveryProfile() {
        for (PolicyProfile profile : PolicyProfile.values()) {
            assertTrue(DetectionMetrics.sameDecisions(run(ScenarioCatalog.byId("L9"), profile),
                    run(ScenarioCatalog.byId("S10"), profile)), profile.name());
        }
    }

    @Test
    void ordinaryReturnSettlesAndAnonymousStackDependsOnThePolicy() {
        for (PolicyProfile profile : PolicyProfile.values()) {
            ReturnRecord ordinary = only(run(ScenarioCatalog.byId("L1"), profile));
            assertEquals(AuthorizationDecision.APPROVE, ordinary.unattended());
            assertTrue(ordinary.settled());
        }
        ReturnRecord legacy = only(run(ScenarioCatalog.byId("A5"), PolicyProfile.LEGACY_TRANSACTION));
        ReturnRecord behaviour = only(run(ScenarioCatalog.byId("A5"), PolicyProfile.CUMULATIVE_BEHAVIOUR));
        assertEquals(80, legacy.legacyScore());
        assertEquals("DENY", legacy.legacyDecision());
        assertEquals(AuthorizationDecision.DENY, legacy.unattended());
        assertFalse(legacy.settled());
        assertEquals(30, behaviour.transactionScore());
        assertEquals(AuthorizationDecision.APPROVE, behaviour.unattended());
        assertTrue(behaviour.settled());
        assertNull(behaviour.customerScore());
    }

@Test
void shadowRecordsTheScoreAndTheEmployeeCeilingIsWhatHolds() {
    ReturnRecord fifth = frauds(run(ScenarioCatalog.byId("S1"), PolicyProfile.CURRENT_SHADOW)).get(4);
    assertEquals(40, fifth.customerScore());
    assertEquals(AuthorizationDecision.APPROVE, fifth.unattended());
    assertTrue(fifth.settled());
    List<ReturnRecord> desk = scored(run(ScenarioCatalog.byId("L8B"), PolicyProfile.CURRENT_SHADOW));
    assertEquals(AuthorizationDecision.APPROVE, desk.get(5).unattended());
    assertEquals(AuthorizationDecision.MANAGER_REVIEW, desk.get(6).unattended());
    assertFalse(desk.get(6).settled());
}

@Test
void frequencyAloneIsALegacyMissAndABehaviourHold() {
        List<ReturnRecord> behaviour = frauds(run(ScenarioCatalog.byId("S1"), PolicyProfile.BEHAVIOUR_AND_EXPOSURE));
        List<ReturnRecord> legacy = frauds(run(ScenarioCatalog.byId("S1"), PolicyProfile.LEGACY_TRANSACTION));
        assertEquals(40, behaviour.get(4).customerScore());
        assertEquals(AuthorizationDecision.MANAGER_REVIEW, behaviour.get(4).unattended());
        assertEquals(AuthorizationDecision.APPROVE, behaviour.get(3).unattended());
        assertEquals(25, legacy.get(4).legacyScore());
        assertEquals(AuthorizationDecision.APPROVE, legacy.get(4).unattended());
        assertTrue(legacy.get(4).settled());
    }

    @Test
    void sameSkuHighValueIsHeldEarlierByLegacyThanByBehaviour() {
        List<ReturnRecord> behaviour = frauds(run(ScenarioCatalog.byId("S3"), PolicyProfile.CUMULATIVE_BEHAVIOUR));
        List<ReturnRecord> legacy = frauds(run(ScenarioCatalog.byId("S3"), PolicyProfile.LEGACY_TRANSACTION));
        assertEquals(AuthorizationDecision.APPROVE, behaviour.get(1).unattended());
        assertEquals(AuthorizationDecision.MANAGER_REVIEW, behaviour.get(3).unattended());
        assertEquals(AuthorizationDecision.MANAGER_REVIEW, legacy.get(1).unattended());
        assertEquals(45, legacy.get(1).legacyScore());
    }

    @Test
    void heldDefectHistoryBlocksTheNextLegitimateReturnOnlyUnderBehaviour() {
        ScenarioRun behaviour = run(ScenarioCatalog.byId("L3"), PolicyProfile.BEHAVIOUR_AND_EXPOSURE);
        ScenarioRun legacy = run(ScenarioCatalog.byId("L3"), PolicyProfile.LEGACY_TRANSACTION);
        ReturnRecord behaviourLast = lastScored(behaviour);
        ReturnRecord legacyLast = lastScored(legacy);
        assertEquals(GroundTruth.LEGITIMATE, behaviourLast.role());
        assertEquals(AuthorizationDecision.MANAGER_REVIEW, behaviourLast.unattended());
        assertEquals(AuthorizationDecision.APPROVE, legacyLast.unattended());
    }

    @Test
    void exposureBoundaryAndRecoveryUseTheProductionComparison() {
        ScenarioRun run = run(ScenarioCatalog.byId("O7"), PolicyProfile.BEHAVIOUR_AND_EXPOSURE);
        List<ReturnRecord> scored = scored(run);
        assertEquals(2, scored.size());
        assertEquals(AuthorizationDecision.MANAGER_REVIEW, scored.get(0).unattended());
        assertFalse(scored.get(0).settled());
        assertEquals(AuthorizationDecision.APPROVE, scored.get(1).unattended());
        assertTrue(scored.get(1).settled());
        assertEquals(0, new BigDecimal("1000.00").compareTo(scored.get(1).customerExposure()));
    }

    @Test
    void duplicateReplayAndQuantityDoNotCreateASecondSettlement() {
        Scenario duplicate = scenario(List.of(
                step(T0, 1L, 10L, 9001L, "12.50", "BOTTLE-003").build(),
                new ReplayStep(T0.plus(1, ChronoUnit.MINUTES))));
        ScenarioRun duplicated = run(duplicate, PolicyProfile.BEHAVIOUR_AND_EXPOSURE);
        assertEquals(1, scored(duplicated).size());
        assertTrue(duplicated.trace().stream().anyMatch(line -> line.contains("DUPLICATE")));

        Scenario retry = scenario(List.of(
                step(T0, 1L, 10L, 9002L, "12.50", "BOTTLE-003").reserveOnly().build(),
                new ReplayStep(T0.plus(1, ChronoUnit.MINUTES))));
        ScenarioRun retried = run(retry, PolicyProfile.BEHAVIOUR_AND_EXPOSURE);
        assertEquals(1, scored(retried).size());
        assertTrue(only(retried).settled());
        assertEquals(0, new BigDecimal("12.50").compareTo(only(retried).amount()));

        ReturnStep first = step(T0, 1L, 10L, 9003L, "40.00", "SKU").stock(1).build();
        ReturnStep second = step(T0.plusSeconds(1), 1L, 10L, 9003L, "40.00", "SKU").stock(1).build();
        ScenarioRun race = run(scenario(List.of(new ConcurrentStep(List.of(first, second)))),
                PolicyProfile.BEHAVIOUR_AND_EXPOSURE);
        assertEquals(1, scored(race).stream().filter(ReturnRecord::settled).count());
        assertEquals(1, race.returns().stream().filter(ReturnRecord::quantityRejected).count());
    }

    @Test
    void restrictionGrantExpiresAndABehaviourGrantDoesNotCoverStopLoss() {
        Instant second = T0.plus(1, ChronoUnit.HOURS);
        Scenario exhaustion = scenario(List.of(
                step(T0, 70L, 10L, 9100L, "599.98", "JACKET-004").build(),
                step(second, 70L, 10L, 9101L, "599.98", "JACKET-004").build(),
                new GrantStep(second.plus(1, ChronoUnit.MINUTES), 90L, RestrictionScope.CUSTOMER, 70L,
                        money("300.00"), When.IF_PRESENT),
                step(second.plus(10, ChronoUnit.MINUTES), 70L, 10L, 9102L, "200.00", "A").build(),
                step(second.plus(20, ChronoUnit.MINUTES), 70L, 10L, 9103L, "150.00", "B").build(),
                step(second.plus(32, ChronoUnit.MINUTES), 70L, 10L, 9104L, "50.00", "C").build()));
        ScenarioRun exhausted = run(exhaustion, PolicyProfile.RESTRICTIONS);
        List<ReturnRecord> restricted = scored(exhausted);
        assertEquals(3, restricted.size());
        assertTrue(restricted.get(0).settled());
        assertFalse(restricted.get(1).settled());
        assertTrue(restricted.get(2).settled());
        List<ReturnRecord> refused = exhausted.returns().stream().filter(ReturnRecord::blockedBeforeScore).toList();
        assertEquals(2, refused.size());
        assertFalse(refused.get(0).scored());
        assertFalse(refused.get(1).scored());
        assertEquals(0, new BigDecimal("150.00").compareTo(refused.get(0).amount()));
        assertEquals(0, new BigDecimal("50.00").compareTo(refused.get(1).amount()));

        Scenario maintained = scenario(List.of(
                step(T0, 75L, 10L, 9200L, "599.98", "JACKET-004").build(),
                step(second, 75L, 10L, 9201L, "599.98", "JACKET-004").build(),
                new GrantStep(second.plus(1, ChronoUnit.MINUTES), 90L, RestrictionScope.CUSTOMER, 75L,
                        money("2000.00"), When.IF_PRESENT),
                new MaintainStep(second.plus(2, ChronoUnit.MINUTES), RestrictionScope.CUSTOMER, 75L),
                step(second.plus(10, ChronoUnit.MINUTES), 75L, 10L, 9202L, "100.00", "AFTER").build()));
        ScenarioRun maintainedRun = run(maintained, PolicyProfile.RESTRICTIONS);
        ReturnRecord afterMaintain = maintainedRun.returns().get(maintainedRun.returns().size() - 1);
        assertTrue(afterMaintain.blockedBeforeScore());
        assertFalse(afterMaintain.scored());
        assertFalse(lastScored(maintainedRun).settled());

        List<Command> cycle = new ArrayList<>();
        for (int index = 0; index < 5; index++) {
            cycle.add(step(T0.plus(index, ChronoUnit.HOURS), 72L, 10L, 9300L + index, "40.00", "CYCLE-" + index).build());
        }
        cycle.add(new GrantStep(T0.plus(4, ChronoUnit.HOURS).plus(5, ChronoUnit.MINUTES), 90L,
                RestrictionScope.CUSTOMER, 72L, money("1000.00"), When.IF_PRESENT));
        cycle.add(new ManagerStep(T0.plus(4, ChronoUnit.HOURS).plus(6, ChronoUnit.MINUTES), 90L,
                ManagerAction.APPROVE, When.IF_HELD));
        cycle.add(step(T0.plus(4, ChronoUnit.HOURS).plus(10, ChronoUnit.MINUTES), 72L, 10L, 9305L, "900.00",
                "CYCLE-BIG").build());
        ScenarioRun reactivated = run(scenario(cycle), PolicyProfile.RESTRICTIONS);
        assertFalse(lastScored(reactivated).settled());
        assertTrue(reactivated.restrictionStates().stream().anyMatch(state -> state.contains("BEHAVIOUR_AND_STOP_LOSS")));
        assertTrue(reactivated.restrictionStates().stream().anyMatch(state -> state.contains("cycle 2")));
    }

    @Test
    void openerCannotApproveAndOldHistoryDropsOut() {
        Scenario self = scenario(List.of(
                step(T0, 76L, 10L, 9400L, "12.50", "BOTTLE-003").route(RouteOverride.AGENT_UNAVAILABLE).build(),
                new ManagerStep(T0.plus(1, ChronoUnit.MINUTES), 10L, ManagerAction.APPROVE, When.IF_HELD)));
        ScenarioRun refused = run(self, PolicyProfile.RESTRICTIONS);
        assertFalse(only(refused).settled());
        assertTrue(refused.trace().stream().anyMatch(line -> line.contains("SEPARATION")));

        List<Command> aged = new ArrayList<>();
        for (int day = 0; day < 5; day++) {
            aged.add(step(T0.plus(day, ChronoUnit.DAYS), 74L, 10L, 9500L + day, "12.50", "OLD-" + day).build());
        }
        aged.add(step(T0.plus(4, ChronoUnit.DAYS).plus(90, ChronoUnit.DAYS).plusSeconds(1),
                74L, 10L, 9505L, "12.50", "LATER").build());
        ReturnRecord later = lastScored(run(scenario(aged), PolicyProfile.CUMULATIVE_BEHAVIOUR));
        assertEquals(0, later.customerScore());
        assertEquals(AuthorizationDecision.APPROVE, later.unattended());
    }

    @Test
    void outageIsNotABehaviourDecisionAndStillCountsAsHistory() {
        ScenarioRun run = run(ScenarioCatalog.byId("O4"), PolicyProfile.BEHAVIOUR_AND_EXPOSURE);
        ReturnRecord first = scored(run).get(0);
        assertEquals("ROUTE_MANAGER_REVIEW", first.governingReason());
        assertEquals(0, first.transactionScore());
        assertFalse(first.settled());
        assertEquals(8, lastScored(run).customerScore());
    }

    @Test
    void metricFixtureMatchesHandCounts() {
        Scenario scenario = new Scenario("M", "fixture", "fixture", Partition.CALIBRATION, GroundTruth.FRAUDULENT,
                true, "", "", "", "", List.of(step(T0, 1L, 10L, 1L, "10.00", "A").build()));
        ScenarioRun run = new ScenarioRun(scenario, PolicyProfile.CUMULATIVE_BEHAVIOUR, "returna-behaviour-v1.1",
                Limits.defaults(), List.of(
                record(GroundTruth.FRAUDULENT, AuthorizationDecision.MANAGER_REVIEW, false, "10.00"),
                record(GroundTruth.FRAUDULENT, AuthorizationDecision.APPROVE, true, "20.00"),
                record(GroundTruth.LEGITIMATE, AuthorizationDecision.APPROVE, true, "5.00"),
                record(GroundTruth.LEGITIMATE, AuthorizationDecision.DENY, false, "7.00"),
                record(GroundTruth.AMBIGUOUS, AuthorizationDecision.MANAGER_REVIEW, false, "9.00")),
                List.of(), List.of(), 0, 0, 0, 0);
        Summary summary = DetectionMetrics.summarize(List.of(run));
        Matrix matrix = summary.transactions();
        assertEquals(1, matrix.truePositives());
        assertEquals(1, matrix.falsePositives());
        assertEquals(1, matrix.trueNegatives());
        assertEquals(1, matrix.falseNegatives());
        assertEquals("0.5000", matrix.precision());
        assertEquals("0.5000", matrix.recall());
        assertEquals("0.5000", matrix.falsePositiveRate());
        assertEquals("0.5000", matrix.f1());
        assertEquals(0, new BigDecimal("20.00").compareTo(summary.fraudSettled()));
        assertEquals(0, new BigDecimal("10.00").compareTo(summary.fraudUnsettled()));
        assertEquals(0, new BigDecimal("7.00").compareTo(summary.legitimateUnsettled()));
        assertEquals(1, summary.ambiguousInterventions());
        assertEquals(1, summary.scenarios().truePositives());
    }

    @Test
    void labelledFraudAttemptsMatchAndOnlyTheDeniedRetryChangesWhoIsScored() {
        DetectionMetrics.Workload shadow = workload(PolicyProfile.CURRENT_SHADOW);
        DetectionMetrics.Workload legacy = workload(PolicyProfile.LEGACY_TRANSACTION);
        DetectionMetrics.Workload behaviour = workload(PolicyProfile.BEHAVIOUR_AND_EXPOSURE);
        DetectionMetrics.Workload restrictions = workload(PolicyProfile.RESTRICTIONS);
        assertEquals(shadow.fraudAttempted(), behaviour.fraudAttempted());
        assertEquals(shadow.fraudAttempted(), restrictions.fraudAttempted());
        assertEquals(shadow.attempted(), behaviour.attempted());
        assertEquals(0, new BigDecimal("30.00").compareTo(shadow.fraudQuantityRejected()));
        assertEquals(0, new BigDecimal("0.00").compareTo(behaviour.fraudQuantityRejected()));
        assertEquals(0, shadow.fraudEvaluated().add(shadow.fraudQuantityRejected()).compareTo(behaviour.fraudEvaluated()));
        assertEquals(0, legacy.fraudEvaluated().compareTo(shadow.fraudEvaluated()));
        assertTrue(restrictions.blockedBeforeScore() > 0);
        assertEquals(0, restrictions.fraudEvaluated().add(restrictions.fraudBlocked())
                .compareTo(restrictions.fraudAttempted()));

        List<List<ScenarioRun>> withoutRestrictions = new ArrayList<>();
        for (PolicyProfile profile : List.of(PolicyProfile.CURRENT_SHADOW, PolicyProfile.LEGACY_TRANSACTION,
                PolicyProfile.LEGACY_WITH_EXPOSURE, PolicyProfile.CUMULATIVE_BEHAVIOUR,
                PolicyProfile.BEHAVIOUR_AND_EXPOSURE)) {
            withoutRestrictions.add(calibration(profile));
        }
        List<List<ScenarioRun>> aligned = DetectionMetrics.aligned(withoutRestrictions);
        BigDecimal commonFraud = DetectionMetrics.summarize(aligned.get(0)).workload().fraudEvaluated();
        for (List<ScenarioRun> group : aligned) {
            assertEquals(0, commonFraud.compareTo(DetectionMetrics.summarize(group).workload().fraudEvaluated()));
        }
    }

    @Test
    void restrictionsRefuseTheNextReturnBeforeScoringIt() {
        ScenarioRun behaviour = run(ScenarioCatalog.byId("S8"), PolicyProfile.BEHAVIOUR_AND_EXPOSURE);
        ScenarioRun restrictions = run(ScenarioCatalog.byId("S8"), PolicyProfile.RESTRICTIONS);
        assertEquals(7, scored(behaviour).size());
        assertEquals(5, scored(restrictions).size());
        List<ReturnRecord> blocked = restrictions.returns().stream().filter(ReturnRecord::blockedBeforeScore).toList();
        assertEquals(2, blocked.size());
        assertTrue(blocked.stream().noneMatch(ReturnRecord::scored));
        assertEquals(0, new BigDecimal("179.98").compareTo(
                blocked.stream().map(ReturnRecord::amount).reduce(BigDecimal.ZERO, BigDecimal::add)));

        ReturnRecord bottle = run(ScenarioCatalog.byId("S1"), PolicyProfile.RESTRICTIONS).returns().stream()
                .filter(record -> record.role() == GroundTruth.LEGITIMATE)
                .findFirst()
                .orElseThrow();
        assertTrue(bottle.blockedBeforeScore());
        assertFalse(bottle.scored());
    }

    @Test
    void shadowScoreIncludesTheCompletedReturnInVelocity() {
        List<Command> commands = new ArrayList<>();
        for (int index = 0; index < 5; index++) {
            commands.add(step(T0.plus(index * 10L, ChronoUnit.MINUTES), 80L + index, 15L, 9600L + index, "12.50",
                    "VEL-" + index).role(GroundTruth.LEGITIMATE).build());
        }
        Scenario scenario = new Scenario("velocity", "velocity", "five completions", Partition.CALIBRATION,
                GroundTruth.LEGITIMATE, true, "", "", "", "", commands);
        ReturnRecord shadow = scored(run(scenario, PolicyProfile.CURRENT_SHADOW)).get(4);
        ReturnRecord enforced = scored(run(scenario, PolicyProfile.BEHAVIOUR_AND_EXPOSURE)).get(4);
        assertEquals(AuthorizationDecision.APPROVE, shadow.unattended());
        assertEquals(AuthorizationDecision.APPROVE, enforced.unattended());
        assertTrue(shadow.settled());
        assertEquals(4, shadow.employeeScore());
        assertEquals(0, enforced.employeeScore());
    }

    @Test
    void tenderValidationIsSeparateAndDoesNotAdoptTheCandidate() {
        assertTrue(ScenarioCatalog.scenarios().stream().noneMatch(scenario -> scenario.id().startsWith("TV-")));
        ScenarioRun quietBase = run(TenderValidationCatalog.byId("TV-P2-L"), PolicyProfile.BEHAVIOUR_AND_EXPOSURE);
        BehaviourPolicy candidate = new BehaviourPolicy();
        candidate.setTenderBase(20);
        ScenarioRun quietRaised = SimulationHarness.run(TenderValidationCatalog.byId("TV-P2-L"),
                PolicyProfile.BEHAVIOUR_AND_EXPOSURE, candidate, Limits.defaults());
        List<ReturnRecord> base = scored(quietBase);
        List<ReturnRecord> raised = scored(quietRaised);
        assertEquals(AuthorizationDecision.APPROVE, base.get(1).unattended());
        assertEquals(32, base.get(1).employeeScore());
        assertEquals(AuthorizationDecision.MANAGER_REVIEW, raised.get(1).unattended());
        assertEquals(44, raised.get(1).employeeScore());
        assertFalse(raised.get(1).settled());
        assertTrue(DetectionMetrics.sameDecisions(
                run(TenderValidationCatalog.byId("TV-P2-L"), PolicyProfile.BEHAVIOUR_AND_EXPOSURE),
                run(TenderValidationCatalog.byId("TV-P2-F"), PolicyProfile.BEHAVIOUR_AND_EXPOSURE)));
        assertTrue(DetectionMetrics.sameDecisions(
                SimulationHarness.run(TenderValidationCatalog.byId("TV-P2-L"), PolicyProfile.BEHAVIOUR_AND_EXPOSURE,
                        candidate, Limits.defaults()),
                SimulationHarness.run(TenderValidationCatalog.byId("TV-P2-F"), PolicyProfile.BEHAVIOUR_AND_EXPOSURE,
                        candidate, Limits.defaults())));

        ScenarioRun approved = SimulationHarness.run(TenderValidationCatalog.byId("TV-M-APPROVE-F"),
                PolicyProfile.BEHAVIOUR_AND_EXPOSURE, candidate, Limits.defaults());
        ScenarioRun denied = SimulationHarness.run(TenderValidationCatalog.byId("TV-M-DENY-F"),
                PolicyProfile.BEHAVIOUR_AND_EXPOSURE, candidate, Limits.defaults());
        assertTrue(scored(approved).get(1).managerApproved());
        assertTrue(scored(approved).get(1).settled());
        assertTrue(scored(denied).get(1).managerDenied());
        assertFalse(scored(denied).get(1).settled());

        BehaviourPolicy shipped = new BehaviourPolicy();
        CandidatePolicy.recommended();
        assertEquals(12, shipped.getTenderBase());
        assertEquals("returna-behaviour-v1.1", shipped.getPolicyVersion());
    }

    @Test
    void seededDrawIsStableAndDefaultsStayOnTheShippedPolicy() throws Exception {
        assertEquals(SimulationStudy.sample(20, 5, 7L), SimulationStudy.sample(20, 5, 7L));
        assertFalse(SimulationStudy.sample(20, 5, 7L).equals(SimulationStudy.sample(20, 5, 8L)));
        BehaviourPolicy policy = new BehaviourPolicy();
        CandidatePolicy.recommended();
        assertEquals(BehaviourPolicy.DEFAULT_VERSION, policy.getPolicyVersion());
        assertEquals(20, policy.getElevatedAt());
        assertEquals(40, policy.getManagerAt());
        assertEquals(70, policy.getHighPriorityAt());
        assertEquals(12, policy.getTenderBase());
        assertEquals(20, CandidatePolicy.recommended().policy().getTenderBase());
        assertEquals("shadow", policy.getEnforcement());
        String properties = Files.readString(Path.of("src/main/resources/application.properties"));
        assertTrue(properties.contains("possim.behaviour.enforcement=shadow"));
        assertTrue(properties.contains("possim.restriction.enforcement=off"));
        assertTrue(properties.contains("possim.exposure.customer-limit=1000.00"));
        assertTrue(properties.contains("possim.exposure.employee-limit=2000.00"));
        assertTrue(properties.contains("possim.behaviour.policy-version=returna-behaviour-v1.1"));
    }

    private static DetectionMetrics.Workload workload(PolicyProfile profile) {
        return DetectionMetrics.summarize(calibration(profile)).workload();
    }

    private static List<ScenarioRun> calibration(PolicyProfile profile) {
        return ScenarioCatalog.scenarios().stream()
                .filter(scenario -> scenario.partition() == Partition.CALIBRATION)
                .map(scenario -> run(scenario, profile))
                .toList();
    }

    private static ScenarioRun run(Scenario scenario, PolicyProfile profile) {
        return SimulationHarness.run(scenario, profile, new BehaviourPolicy(), Limits.defaults());
    }

    private static Scenario scenario(List<Command> commands) {
        return new Scenario("inline", "inline", "inline", Partition.CALIBRATION, GroundTruth.OPERATIONAL,
                true, "", "", "", "", commands);
    }

    private static ReturnStep.Builder step(Instant at, long customer, long employee, long sale, String amount, String sku) {
        return ReturnStep.at(at).customer(customer).employee(employee).sale(sale).amount(amount).sku(sku)
                .role(GroundTruth.OPERATIONAL);
    }

    private static BigDecimal money(String value) {
        return new BigDecimal(value).setScale(2);
    }

    private static ReturnRecord only(ScenarioRun run) {
        List<ReturnRecord> scored = scored(run);
        assertEquals(1, scored.size());
        return scored.get(0);
    }

    private static ReturnRecord lastScored(ScenarioRun run) {
        List<ReturnRecord> scored = scored(run);
        return scored.get(scored.size() - 1);
    }

    private static List<ReturnRecord> scored(ScenarioRun run) {
        return run.returns().stream().filter(ReturnRecord::scored).toList();
    }

    private static List<ReturnRecord> frauds(ScenarioRun run) {
        return scored(run).stream().filter(record -> record.role() == GroundTruth.FRAUDULENT).toList();
    }

    private static ReturnRecord record(GroundTruth role, AuthorizationDecision decision, boolean settled, String amount) {
        return new ReturnRecord(1L, role, T0, new BigDecimal(amount).setScale(2), true, false, false, false, decision,
                decision.name(), settled, false, false, false, 0, 0, 0, "NORMAL", 0, "APPROVE",
                false, false, BigDecimal.ZERO.setScale(2), BigDecimal.ZERO.setScale(2), "", "");
    }
}
