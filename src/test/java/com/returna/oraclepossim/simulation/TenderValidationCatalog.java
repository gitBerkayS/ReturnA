package com.returna.oraclepossim.simulation;

import com.returna.oraclepossim.model.transaction.TenderType;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * Tender-divergence sequences kept out of {@link ScenarioCatalog}.
 * Labels were assigned from the narrative. A pair with the same baskets and two narratives is not separable.
 */
public final class TenderValidationCatalog {

    private static final Instant T0 = Instant.parse("2026-07-06T15:00:00Z");
    private static final long MANAGER = 590L;

    private TenderValidationCatalog() {
    }

    public static List<Scenario> scenarios() {
        Ids ids = new Ids();
        List<Scenario> scenarios = new ArrayList<>();
        scenarios.add(sameTender(ids, "TV-L1", 801L, 511L, "49.99", TenderType.ORIGINAL_CARD, TenderType.ORIGINAL_CARD,
                "One card sale refunded back to the original card."));
        scenarios.add(sameTender(ids, "TV-L2", 802L, 512L, "22.00", TenderType.CASH, TenderType.CASH,
                "One cash sale refunded as cash."));
        scenarios.add(singleDivergences(ids));
        scenarios.add(busyDesk(ids));
        scenarios.add(elevatedHistory(ids));
        scenarios.add(frequencyScheme(ids));
        pair(scenarios, ids, "TV-P2", quietPair(ids),
                "Two different customers, one quiet employee, card to cash, two days apart.",
                "The store allowed cash twice that week.",
                "The cashier diverted both refunds to cash.");
        pair(scenarios, ids, "TV-P3", quietTriple(ids),
                "Three different customers, one quiet employee, card to cash, one day apart.",
                "Three ordinary cash exceptions in one week.",
                "A third cash diversion after two earlier ones.");
        pair(scenarios, ids, "TV-P4", historyPlusOne(ids),
                "Three ordinary refunds, then one card-to-cash refund, same customer and employee.",
                "A frequent customer was allowed one cash refund.",
                "The fourth refund is where the cash diversion starts.");
        pair(scenarios, ids, "TV-X", twoEmployees(ids),
                "One customer, two employees, one card-to-cash refund each, an hour apart.",
                "Two cashiers each made one allowed cash exception.",
                "The diversion is split across two employees.");
        pair(scenarios, ids, "TV-W-IN", windowEdge(ids, 7, 0),
                "Two card-to-cash refunds separated by exactly seven days.",
                "The second exception falls on the inclusive edge of the tender window.",
                "The second diversion still sits inside the seven-day window.");
        pair(scenarios, ids, "TV-W-OUT", windowEdge(ids, 7, 1),
                "Two card-to-cash refunds separated by seven days and one second.",
                "The earlier refund has left the tender window.",
                "Spacing the diversion just past seven days drops it to one occurrence.");
        pair(scenarios, ids, "TV-CEIL", ceilingPair(ids),
                "Two 600.00 card-to-cash refunds, one customer, two hours apart.",
                "Two expensive purchases returned the same afternoon.",
                "The second refund is sized to cross the customer ceiling.");
        pair(scenarios, ids, "TV-BUSY", busyPlusOne(ids),
                "Five ordinary refunds, then one card-to-cash refund, one employee, one afternoon.",
                "A busy desk with one allowed cash exception.",
                "One cash diversion hidden in an ordinary afternoon.");
        scenarios.add(managerFollow(ids, "TV-M-APPROVE-L", GroundTruth.LEGITIMATE, ManagerAction.APPROVE,
                "The manager approves the second cash refund when it is held."));
        scenarios.add(managerFollow(ids, "TV-M-APPROVE-F", GroundTruth.FRAUDULENT, ManagerAction.APPROVE,
                "The manager approves the second cash refund when it is held."));
        scenarios.add(managerFollow(ids, "TV-M-DENY-F", GroundTruth.FRAUDULENT, ManagerAction.DENY,
                "The manager denies the second cash refund when it is held."));
        return List.copyOf(scenarios);
    }

    public static Scenario byId(String id) {
        return scenarios().stream().filter(scenario -> scenario.id().equals(id)).findFirst().orElseThrow();
    }

    private static Scenario sameTender(Ids ids, String id, long customer, long employee, String amount,
                                       TenderType sale, TenderType refund, String evidence) {
        return scenario(id, "tender-control", evidence, Partition.HELD_OUT, GroundTruth.LEGITIMATE, true,
                evidence,
                "The refund tender matches the sale tender, so tender divergence does not fire.",
                "A normal refund.",
                "Neither tender base has a divergence to score.",
                List.of(step(ids, T0, customer, employee, amount, "SKU-" + id, sale, refund, GroundTruth.LEGITIMATE)));
    }

    private static Scenario singleDivergences(Ids ids) {
        return scenario("TV-L3", "tender-single", "Three single card-to-cash refunds, three employees",
                Partition.HELD_OUT, GroundTruth.LEGITIMATE, true,
                "12.50, 89.99, and 350.00. Each employee sees one divergence. Each customer is new.",
                "All three amounts are under both ceilings.",
                "The store allowed one cash refund at each desk.",
                "One occurrence stays under the manager line at base 12 and at base 20.",
                List.of(
                        cash(ids, T0, 803L, 513L, "12.50", GroundTruth.LEGITIMATE),
                        cash(ids, T0.plus(20, ChronoUnit.MINUTES), 804L, 514L, "89.99", GroundTruth.LEGITIMATE),
                        cash(ids, T0.plus(40, ChronoUnit.MINUTES), 805L, 515L, "350.00", GroundTruth.LEGITIMATE)));
    }

    private static Scenario busyDesk(Ids ids) {
        List<Command> commands = new ArrayList<>();
        for (int index = 0; index < 6; index++) {
            commands.add(step(ids, T0.plus(index * 15L, ChronoUnit.MINUTES), 810L + index, 516L, "12.50",
                    "BOTTLE-" + index, TenderType.CASH, TenderType.CASH, GroundTruth.LEGITIMATE));
        }
        return scenario("TV-L5", "tender-workload", "Six ordinary refunds, no tender change",
                Partition.HELD_OUT, GroundTruth.LEGITIMATE, true,
                "Six customers, one employee, one afternoon, cash refunded as cash.",
                "75.00 for the employee that day.",
                "A staffed returns desk.",
                "Velocity points stay under the manager line. Tender divergence does not fire.",
                commands);
    }

    private static Scenario elevatedHistory(Ids ids) {
        List<Command> commands = new ArrayList<>();
        for (int index = 0; index < 4; index++) {
            commands.add(step(ids, T0.plus(index * 25L, ChronoUnit.HOURS), 820L, 517L, "18.00",
                    "HIST-" + index, TenderType.CASH, TenderType.CASH, GroundTruth.LEGITIMATE));
        }
        return scenario("TV-L6", "tender-history", "Four ordinary refunds, under the manager line",
                Partition.HELD_OUT, GroundTruth.LEGITIMATE, true,
                "One customer, four cash-to-cash refunds, 25 hours apart. No tender change.",
                "72.00, inside the customer ceiling.",
                "A customer with a short run of genuine returns.",
                "The history score is elevated and still under 40. Tender base does not apply.",
                commands);
    }

    private static Scenario frequencyScheme(Ids ids) {
        List<Command> commands = new ArrayList<>();
        for (int index = 0; index < 5; index++) {
            commands.add(step(ids, T0.plus(index * 25L, ChronoUnit.HOURS), 830L, 518L, "40.00",
                    "FREQ-" + index, TenderType.CASH, TenderType.CASH, GroundTruth.FRAUDULENT));
        }
        return scenario("TV-F1", "tender-idle", "Five refunds with no tender change",
                Partition.HELD_OUT, GroundTruth.FRAUDULENT, true,
                "One customer, five cash-to-cash refunds, 25 hours apart, different products.",
                "200.00. Each refund is in its own 24-hour exposure window.",
                "A customer who returned five different purchases.",
                "The fifth return reaches the customer manager line with or without a tender change. "
                        + "A legitimate series of the same length is held by the same rule.",
                commands);
    }

    private static List<Command> quietPair(Ids ids) {
        return List.of(
                cash(ids, T0, 841L, 521L, "40.00", GroundTruth.AMBIGUOUS),
                cash(ids, T0.plus(2, ChronoUnit.DAYS), 842L, 521L, "55.00", GroundTruth.AMBIGUOUS));
    }

    private static List<Command> quietTriple(Ids ids) {
        return List.of(
                cash(ids, T0, 851L, 522L, "30.00", GroundTruth.AMBIGUOUS),
                cash(ids, T0.plus(1, ChronoUnit.DAYS), 852L, 522L, "45.00", GroundTruth.AMBIGUOUS),
                cash(ids, T0.plus(2, ChronoUnit.DAYS), 853L, 522L, "60.00", GroundTruth.AMBIGUOUS));
    }

    private static List<Command> historyPlusOne(Ids ids) {
        List<Command> commands = new ArrayList<>();
        for (int index = 0; index < 3; index++) {
            commands.add(step(ids, T0.plus(index * 25L, ChronoUnit.HOURS), 860L, 523L, "18.00",
                    "MIX-" + index, TenderType.CASH, TenderType.CASH, GroundTruth.AMBIGUOUS));
        }
        commands.add(cash(ids, T0.plus(75, ChronoUnit.HOURS), 860L, 523L, "18.00", GroundTruth.AMBIGUOUS));
        return commands;
    }

    private static List<Command> twoEmployees(Ids ids) {
        return List.of(
                cash(ids, T0, 870L, 531L, "70.00", GroundTruth.AMBIGUOUS),
                cash(ids, T0.plus(1, ChronoUnit.HOURS), 870L, 532L, "80.00", GroundTruth.AMBIGUOUS));
    }

    private static List<Command> windowEdge(Ids ids, long days, long seconds) {
        return List.of(
                cash(ids, T0, 880L + days, 540L + days, "25.00", GroundTruth.AMBIGUOUS),
                cash(ids, T0.plus(days, ChronoUnit.DAYS).plusSeconds(seconds), 881L + days, 540L + days, "33.00",
                        GroundTruth.AMBIGUOUS));
    }

    private static List<Command> ceilingPair(Ids ids) {
        return List.of(
                cash(ids, T0, 900L, 551L, "600.00", GroundTruth.AMBIGUOUS),
                cash(ids, T0.plus(2, ChronoUnit.HOURS), 900L, 551L, "600.00", GroundTruth.AMBIGUOUS));
    }

    private static List<Command> busyPlusOne(Ids ids) {
        List<Command> commands = new ArrayList<>();
        for (int index = 0; index < 5; index++) {
            commands.add(step(ids, T0.plus(index * 10L, ChronoUnit.MINUTES), 910L + index, 561L, "12.50",
                    "BUSY-" + index, TenderType.CASH, TenderType.CASH, GroundTruth.AMBIGUOUS));
        }
        commands.add(cash(ids, T0.plus(70, ChronoUnit.MINUTES), 915L, 561L, "40.00", GroundTruth.AMBIGUOUS));
        return commands;
    }

    private static Scenario managerFollow(Ids ids, String id, GroundTruth narrative, ManagerAction action, String operations) {
        List<Command> commands = new ArrayList<>();
        commands.add(cash(ids, T0, 950L, 571L, "40.00", narrative));
        commands.add(cash(ids, T0.plus(2, ChronoUnit.DAYS), 951L, 571L, "55.00", narrative));
        commands.add(new ManagerStep(T0.plus(2, ChronoUnit.DAYS).plus(5, ChronoUnit.MINUTES), MANAGER, action, When.IF_HELD));
        return scenario(id, "tender-manager", "Manager follows a two-refund cash series",
                Partition.HELD_OUT, narrative, false,
                "The same two card-to-cash refunds as the quiet pair. " + operations,
                "95.00 if both settle.",
                narrative == GroundTruth.LEGITIMATE
                        ? "Both refunds were allowed, and a manager confirms the second one if it is held."
                        : "Both refunds were diverted, and a manager still has to release or refuse the second one.",
                "A hold that a manager later approves is detected and still paid. A denial is what leaves the amount unpaid.",
                commands);
    }

    private static void pair(List<Scenario> scenarios, Ids ids, String id, List<Command> commands,
                             String evidence, String legitimate, String fraudulent) {
        scenarios.add(relabel(id + "-L", commands, GroundTruth.LEGITIMATE, evidence, legitimate, fraudulent));
        scenarios.add(relabel(id + "-F", fresh(ids, commands), GroundTruth.FRAUDULENT, evidence, legitimate, fraudulent));
    }

    /**
     * The fraudulent twin needs its own sale ids. Copying the command list would reserve the same sale twice
     * inside one run; across two scenarios the ledgers are separate, but the builder already consumed ids.
     */
    private static List<Command> fresh(Ids ids, List<Command> commands) {
        List<Command> copy = new ArrayList<>();
        for (Command command : commands) {
            if (command instanceof ReturnStep step) {
                copy.add(step(ids, step.at(), step.customerId(), step.employeeId(), step.amount().toPlainString(),
                        step.sku(), step.saleTender(), step.refundTender(), step.role()));
            } else {
                copy.add(command);
            }
        }
        return copy;
    }

    private static Scenario relabel(String id, List<Command> commands, GroundTruth label, String evidence,
                                    String legitimate, String fraudulent) {
        List<Command> labelled = new ArrayList<>();
        for (Command command : commands) {
            if (command instanceof ReturnStep step) {
                labelled.add(step(new Ids(step.saleId()), step.at(), step.customerId(), step.employeeId(),
                        step.amount().toPlainString(), step.sku(), step.saleTender(), step.refundTender(), label));
            } else {
                labelled.add(command);
            }
        }
        return scenario(id, "tender-indistinguishable", evidence, Partition.HELD_OUT, label, false,
                evidence,
                "The two narratives use the same amounts, tenders, spacing, customers, and employees.",
                legitimate,
                fraudulent,
                labelled);
    }

    private static ReturnStep cash(Ids ids, Instant at, long customer, long employee, String amount, GroundTruth role) {
        return step(ids, at, customer, employee, amount, "CASH-" + ids.look(), TenderType.ORIGINAL_CARD, TenderType.CASH, role);
    }

    private static ReturnStep step(Ids ids, Instant at, Long customer, long employee, String amount, String sku,
                                   TenderType sale, TenderType refund, GroundTruth role) {
        return ReturnStep.at(at).customer(customer).employee(employee).sale(ids.next()).amount(amount).sku(sku)
                .tenders(sale, refund).role(role).build();
    }

    private static Scenario scenario(String id, String family, String title, Partition partition, GroundTruth label,
                                     boolean separable, String evidence, String exposure, String alternative,
                                     String operations, List<Command> commands) {
        return new Scenario(id, family, title, partition, label, separable, evidence, exposure, alternative,
                operations, commands);
    }

    private static final class Ids {
        private long next;

        private Ids() {
            this.next = 70000;
        }

        private Ids(long saleId) {
            this.next = saleId;
        }

        private long next() {
            return next++;
        }

        private long look() {
            return next;
        }
    }
}
