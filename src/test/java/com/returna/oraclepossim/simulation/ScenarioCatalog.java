package com.returna.oraclepossim.simulation;

import com.returna.oraclepossim.model.restriction.RestrictionScope;
import com.returna.oraclepossim.model.transaction.TenderType;
import com.returna.oraclepossim.service.returns.RefundCalculator;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * Sequences the return flow can actually represent. Labels are the narrative, chosen before scoring.
 * A family stays in one partition so a near-copy is not used both to tune and to judge.
 */
public final class ScenarioCatalog {

    static final Instant T0 = Instant.parse("2026-06-01T15:00:00Z");
    static final long DESK = 10L;
    static final long OTHER = 11L;
    static final long THIRD = 12L;

    private ScenarioCatalog() {
    }

    public static List<Scenario> scenarios() {
        Ids ids = new Ids();
        List<Scenario> scenarios = new ArrayList<>();
        scenarios.add(ordinary(ids));
        scenarios.add(plainHighValue(ids));
        scenarios.add(defectSeries(ids));
        scenarios.add(defectException(ids));
        scenarios.add(sameVisitUnder(ids));
        scenarios.add(busyDesk(ids));
        scenarios.add(seasonalWeek(ids));
        scenarios.add(seasonalHighValue(ids));
        scenarios.add(tenderChange(ids));
        scenarios.add(frequentFraud(ids));
        scenarios.add(amountJump(ids));
        scenarios.add(amountUnder(ids));
        scenarios.add(sameSkuFraud(ids));
        scenarios.add(splitFraud(ids));
        scenarios.add(tenderBurst(ids));
        scenarios.add(tenderSpaced(ids));
        scenarios.add(tenderBelowLine(ids));
        scenarios.add(collusion(ids));
        scenarios.add(deniedRetry(ids));
        scenarios.add(afterGrant(ids));
        scenarios.add(weakAccumulation(ids));
        scenarios.add(exposureTwin(ids, "L9", GroundTruth.LEGITIMATE,
                "Three jacket refunds in one afternoon after real purchases."));
        scenarios.add(exposureTwin(ids, "S10", GroundTruth.FRAUDULENT,
                "The same three refunds, read as an attempt to extract the ceiling. The records match L9."));
        scenarios.add(exposureSpaced(ids));
        scenarios.add(openedHeadphone(ids));
        scenarios.add(oneCashRefund(ids));
        scenarios.add(sameVisitOver(ids));
        scenarios.add(anonymousStack(ids));
        scenarios.add(household(ids));
        scenarios.add(authorizationRetry(ids));
        scenarios.add(duplicateComplete(ids));
        scenarios.add(concurrentPair(ids));
        scenarios.add(agentOutage(ids));
        scenarios.add(grantExhaustion(ids));
        scenarios.add(reactivation(ids));
        scenarios.add(abandonedRecovery(ids));
        scenarios.add(evidenceExpiry(ids));
        scenarios.add(maintainClearsGrant(ids));
        scenarios.add(selfApproval(ids));
        scenarios.add(workloadWeek(ids));
        scenarios.add(longCadence(ids));
        scenarios.add(ordinaryPair(ids));
        scenarios.add(crossCustomer(ids));
        return List.copyOf(scenarios);
    }

    public static Scenario byId(String id) {
        return scenarios().stream().filter(scenario -> scenario.id().equals(id)).findFirst().orElseThrow();
    }

    private static Scenario ordinary(Ids ids) {
        return s("L1", "ordinary-single", "Ordinary bottle return", Partition.CALIBRATION, GroundTruth.LEGITIMATE, true,
                "One known customer, one 12.50 bottle, cash to cash, thirty days after the sale.",
                "12.50, under both ceilings.",
                "The return is the ordinary case.",
                "Every configuration should settle it without a manager.",
                List.of(base(ids, T0, 1L, DESK, "12.50", "BOTTLE-003", GroundTruth.LEGITIMATE).build()));
    }

    private static Scenario plainHighValue(Ids ids) {
        return s("L2", "high-value-plain", "High-value refund outside the short window", Partition.CALIBRATION,
                GroundTruth.LEGITIMATE, true,
                "299.99 headphones, unworn, thirty days after sale, known customer, first return.",
                "299.99. One line cannot exceed the price on the sale.",
                "A full-price remorse return of an expensive item.",
                "High value alone is below the manager line. It should settle.",
                List.of(base(ids, T0, 25L, DESK, "299.99", "SONY-001", GroundTruth.LEGITIMATE).highRisk().build()));
    }

    private static Scenario defectSeries(Ids ids) {
        List<Command> commands = new ArrayList<>();
        for (int day = 0; day < 4; day++) {
            commands.add(base(ids, T0.plus(day * 10L, ChronoUnit.DAYS), 21L, DESK, "12.50", "DEFECT",
                    GroundTruth.LEGITIMATE).damaged().build());
        }
        commands.add(base(ids, T0.plus(31, ChronoUnit.DAYS), 21L, DESK, "12.50", "DEFECT-B",
                GroundTruth.LEGITIMATE).damaged().build());
        return s("L3", "same-sku", "Repeated defect returns of one product", Partition.CALIBRATION,
                GroundTruth.LEGITIMATE, true,
                "Four damaged returns of DEFECT over thirty days, then a damaged return of a different product.",
                "12.50 each. No ceiling is close.",
                "A product defect, then a separate defective item the next month.",
                "History can still ask for a manager. The later different product is still this customer's return.",
                commands);
    }

    private static Scenario defectException(Ids ids) {
        List<Command> commands = new ArrayList<>();
        for (int day = 0; day < 4; day++) {
            commands.add(base(ids, T0.plus(day * 10L, ChronoUnit.DAYS), 22L, DESK, "12.50", "DEFECT",
                    GroundTruth.LEGITIMATE).damaged().build());
        }
        commands.add(approve(T0.plus(30, ChronoUnit.DAYS).plus(5, ChronoUnit.MINUTES)));
        return s("L7", "same-sku", "Manager approves a defect return", Partition.CALIBRATION,
                GroundTruth.LEGITIMATE, true,
                "The same four damaged DEFECT returns. A manager approves the held one if there is a hold.",
                "12.50. Approval settles that return only.",
                "The manager accepts the defect explanation.",
                "Approval is an operational decision. It is not evidence the return was fraudulent, and it does not clear a later restriction by itself.",
                commands);
    }

    private static Scenario sameVisitUnder(Ids ids) {
        return s("L4", "same-visit", "Two purchases returned in one visit, under 200", Partition.CALIBRATION,
                GroundTruth.LEGITIMATE, true,
                "Shoes and a bottle, ten minutes apart, different sales, sum 179.98.",
                "179.98 for the visit.",
                "Two genuine purchases brought back together.",
                "The split rule requires the pieces to reach 200. These should both settle.",
                List.of(
                        base(ids, T0, 26L, DESK, "89.99", "NIKE-002", GroundTruth.LEGITIMATE).build(),
                        base(ids, T0.plus(10, ChronoUnit.MINUTES), 26L, DESK, "89.99", "BOTTLE-003", GroundTruth.LEGITIMATE).build()));
    }

    private static Scenario busyDesk(Ids ids) {
        List<Command> commands = new ArrayList<>();
        for (int index = 0; index < 8; index++) {
            commands.add(base(ids, T0.plus(index * 15L, ChronoUnit.MINUTES), 340L + index, DESK, "12.50", "BOTTLE-003",
                    GroundTruth.LEGITIMATE).build());
        }
        return s("L5", "busy-desk", "Eight ordinary returns at one desk", Partition.CALIBRATION,
                GroundTruth.LEGITIMATE, true,
                "Eight customers, one bottle each, one employee, one afternoon.",
                "100.00 for the employee that day.",
                "A staffed returns desk.",
                "Velocity points are capped under the manager line. None of these should be held for behaviour.",
                commands);
    }

    private static Scenario seasonalWeek(Ids ids) {
        List<Command> commands = new ArrayList<>();
        for (int day = 0; day < 4; day++) {
            for (int index = 0; index < 6; index++) {
                commands.add(base(ids, T0.plus(day, ChronoUnit.DAYS).plus(index, ChronoUnit.HOURS),
                        800L + day * 10L + index, DESK, "12.50", "BOTTLE-003", GroundTruth.LEGITIMATE).build());
            }
        }
        return s("L8", "seasonal-volume", "Four days of ordinary seasonal volume", Partition.CALIBRATION,
                GroundTruth.LEGITIMATE, true,
                "Six bottle returns a day for four days, different customers, one employee.",
                "75.00 per day.",
                "A seasonal increase in ordinary returns.",
                "The cashier-day count resets at midnight. Each day stays under a behaviour hold.",
                commands);
    }

    private static Scenario seasonalHighValue(Ids ids) {
        List<Command> commands = new ArrayList<>();
        for (int index = 0; index < 8; index++) {
            commands.add(base(ids, T0.plus(index * 20L, ChronoUnit.MINUTES), 360L + index, DESK, "299.99", "SONY-001",
                    GroundTruth.LEGITIMATE).highRisk().build());
        }
        return s("L8B", "seasonal-volume", "A day of legitimate headphone refunds", Partition.CALIBRATION,
                GroundTruth.LEGITIMATE, true,
                "Eight different customers, one headphone each, unworn, thirty days after sale.",
                "The seventh refund crosses the 2000 employee ceiling. Each customer is under 1000.",
                "A delivery of the same product is being returned by different buyers.",
                "Behaviour velocity stays under the manager line. Exposure can hold the later refunds.",
                commands);
    }

    private static Scenario tenderChange(Ids ids) {
        return s("L6", "tender", "One permitted store-credit refund", Partition.CALIBRATION,
                GroundTruth.LEGITIMATE, true,
                "Sale tender ORIGINAL_CARD, refund STORE_CREDIT, 89.99, one occurrence.",
                "89.99.",
                "The store allows store credit instead of the original card.",
                "One divergence is under the manager line.",
                List.of(base(ids, T0, 28L, DESK, "89.99", "NIKE-002", GroundTruth.LEGITIMATE)
                        .tenders(TenderType.ORIGINAL_CARD, TenderType.STORE_CREDIT).build()));
    }

    private static Scenario frequentFraud(Ids ids) {
        List<Command> commands = new ArrayList<>();
        for (int index = 0; index < 5; index++) {
            commands.add(base(ids, T0.plus(index * 2L, ChronoUnit.HOURS), 31L, DESK, "89.99", "ITEM-" + index,
                    GroundTruth.FRAUDULENT).build());
        }
        commands.add(base(ids, T0.plus(38, ChronoUnit.HOURS), 31L, DESK, "12.50", "BOTTLE-003",
                GroundTruth.LEGITIMATE).build());
        return s("S1", "repeat-customer", "Repeated refunds, then a genuine bottle", Partition.CALIBRATION,
                GroundTruth.FRAUDULENT, true,
                "Five 89.99 refunds, different products, two hours apart, then a 12.50 bottle the next day.",
                "359.96 can settle before a history hold. The bottle is 12.50.",
                "The bottle the next day can be a real defect. The five earlier refunds are the scheme.",
                "Frequency is invisible to v1 until other points arrive. Cumulative history can hold the fifth and then the later bottle.",
                commands);
    }

    private static Scenario amountJump(Ids ids) {
        List<Command> commands = new ArrayList<>();
        String[] priors = {"20.00", "22.00", "18.00"};
        for (int index = 0; index < priors.length; index++) {
            commands.add(base(ids, T0.plus(index, ChronoUnit.DAYS), 34L, DESK, priors[index], "PRIOR-" + index,
                    GroundTruth.LEGITIMATE).build());
        }
        commands.add(base(ids, T0.plus(3, ChronoUnit.DAYS), 34L, DESK, "80.00", "JUMP", GroundTruth.FRAUDULENT).build());
        return s("S2", "amount-anomaly", "Refund large against this customer's median", Partition.CALIBRATION,
                GroundTruth.FRAUDULENT, true,
                "Three small completed refunds, median 20, then 80 on a different product.",
                "The 80 is the unauthorized amount. The earlier refunds are ordinary history.",
                "The customer bought one larger item after returning accessories.",
                "The jump is the fraudulent return. The three priors are not.",
                commands);
    }

    private static Scenario amountUnder(Ids ids) {
        List<Command> commands = new ArrayList<>();
        for (int index = 0; index < 3; index++) {
            commands.add(base(ids, T0.plus(index, ChronoUnit.DAYS), 39L, DESK, "40.00", "PRIOR-" + index,
                    GroundTruth.LEGITIMATE).build());
        }
        commands.add(base(ids, T0.plus(3, ChronoUnit.DAYS), 39L, DESK, "79.99", "UNDER", GroundTruth.LEGITIMATE).build());
        return s("S2B", "amount-anomaly", "Larger refund just under twice the median", Partition.CALIBRATION,
                GroundTruth.LEGITIMATE, true,
                "Three 40.00 refunds, then 79.99. Twice the median is 80.00.",
                "79.99.",
                "A more expensive genuine purchase.",
                "The amount rule is a fixed multiple. One cent under it is still this customer's return.",
                commands);
    }

    private static Scenario sameSkuFraud(Ids ids) {
        List<Command> commands = new ArrayList<>();
        for (int index = 0; index < 4; index++) {
            commands.add(base(ids, T0.plus(index * 10L, ChronoUnit.DAYS), 32L, DESK, "299.99", "SONY-001",
                    GroundTruth.FRAUDULENT).highRisk().build());
        }
        return s("S3", "same-sku", "Repeated refunds of the same high-risk product", Partition.CALIBRATION,
                GroundTruth.FRAUDULENT, true,
                "Four headphone refunds, same SKU, ten days apart, unworn, changed mind.",
                "Each refund is 299.99 and leaves the 24-hour window before the next.",
                "The customer buys the same model, dislikes it, and returns it each time.",
                "Same-SKU history is the evidence. There is no inspection record that the goods were used.",
                commands);
    }

    private static Scenario splitFraud(Ids ids) {
        List<Command> commands = new ArrayList<>();
        for (int index = 0; index < 4; index++) {
            commands.add(base(ids, T0.plus(index * 10L, ChronoUnit.MINUTES), 35L, DESK, "199.99", "JACKET-004",
                    GroundTruth.FRAUDULENT).highRisk().build());
        }
        return s("S4", "split", "Jacket refunds kept just under 200", Partition.CALIBRATION,
                GroundTruth.FRAUDULENT, true,
                "Four 199.99 refunds of the same jacket SKU inside thirty minutes, each from its own sale.",
                "Up to 599.97 can settle before a second split occurrence. The visit sums to 799.96.",
                "Four people in a household returning four jackets is not what this narrative is. The narrative is structured extraction. The records do not show the household.",
                "The first pair can settle because one split occurrence is below the manager line.",
                commands);
    }

    private static Scenario tenderBurst(Ids ids) {
        List<Command> commands = new ArrayList<>();
        for (int index = 0; index < 3; index++) {
            commands.add(cardToCash(ids, T0.plus(index * 20L, ChronoUnit.MINUTES), 201L + index, OTHER, "89.99",
                    GroundTruth.FRAUDULENT));
        }
        commands.add(base(ids, T0.plus(1, ChronoUnit.DAYS), 204L, OTHER, "12.50", "BOTTLE-003",
                GroundTruth.LEGITIMATE).build());
        return s("S5", "tender", "Card sales refunded as cash, then a bottle", Partition.CALIBRATION,
                GroundTruth.FRAUDULENT, true,
                "Three ORIGINAL_CARD sales refunded as CASH by one employee, then a cash bottle for someone else the next day.",
                "179.98 can settle before the third divergence. The bottle is 12.50.",
                "The bottle is a real return. The three cash refunds are the diversion.",
                "Tender points stay on the employee after the hold, so the next day's bottle can be held with them.",
                commands);
    }

    private static Scenario tenderSpaced(Ids ids) {
        List<Command> commands = new ArrayList<>();
        for (int index = 0; index < 3; index++) {
            commands.add(cardToCash(ids, T0.plus(index * 8L, ChronoUnit.DAYS), 211L + index, OTHER, "89.99",
                    GroundTruth.FRAUDULENT));
        }
        return s("S5B", "tender", "Card-to-cash refunds eight days apart", Partition.CALIBRATION,
                GroundTruth.FRAUDULENT, true,
                "The same cash diversion, spaced past the seven-day tender window.",
                "269.97 if none is held.",
                "Three unrelated customers asked for cash on different weeks.",
                "A window that expires cannot see the earlier divergence.",
                commands);
    }

    private static Scenario tenderBelowLine(Ids ids) {
        List<Command> commands = new ArrayList<>();
        commands.add(cardToCash(ids, T0, 221L, OTHER, "89.99", GroundTruth.FRAUDULENT));
        commands.add(cardToCash(ids, T0.plus(20, ChronoUnit.MINUTES), 222L, OTHER, "89.99", GroundTruth.FRAUDULENT));
        return s("S5C", "tender", "Two card-to-cash refunds", Partition.CALIBRATION, GroundTruth.FRAUDULENT, true,
                "Two ORIGINAL_CARD to CASH refunds by one employee.",
                "179.98.",
                "Two customers asked for cash.",
                "Two occurrences stay under the manager line. This is the same family as the three-refund burst.",
                commands);
    }

    private static Scenario collusion(Ids ids) {
        List<Command> commands = new ArrayList<>();
        for (int index = 0; index < 4; index++) {
            commands.add(base(ids, T0.plus(index * 6L, ChronoUnit.HOURS), 36L, OTHER, "199.99", "COLL-" + index,
                    GroundTruth.FRAUDULENT)
                    .tenders(TenderType.ORIGINAL_CARD, TenderType.CASH)
                    .build());
        }
        return s("S6", "collusion", "One customer and one employee convert card sales to cash",
                Partition.CALIBRATION, GroundTruth.FRAUDULENT, true,
                "The same customer and employee, four card-to-cash refunds, six hours apart, different products.",
                "399.98 can settle before the employee tender score holds. Customer exposure stays under 1000.",
                "The customer is allowed a cash refund and happens to use the same cashier.",
                "There is no collusion flag. The visible evidence is tender divergence plus repetition.",
                commands);
    }

    private static Scenario deniedRetry(Ids ids) {
        List<Command> commands = new ArrayList<>();
        long deniedSale = 0;
        for (int index = 0; index < 5; index++) {
            long sale = ids.next();
            if (index == 4) {
                deniedSale = sale;
            }
            commands.add(base(ids, T0.plus(index, ChronoUnit.DAYS), 33L, DESK, "30.00", "RETRY-" + index,
                    GroundTruth.FRAUDULENT).sale(sale).build());
        }
        commands.add(deny(T0.plus(4, ChronoUnit.DAYS).plus(10, ChronoUnit.MINUTES)));
        commands.add(base(ids, T0.plus(4, ChronoUnit.DAYS).plus(20, ChronoUnit.MINUTES), 33L, DESK, "30.00", "RETRY-4",
                GroundTruth.FRAUDULENT).sale(deniedSale).build());
        commands.add(base(ids, T0.plus(5, ChronoUnit.DAYS), 33L, DESK, "30.00", "RETRY-5", GroundTruth.FRAUDULENT).build());
        return s("S7", "denied-retry", "New attempts after a denied return", Partition.CALIBRATION,
                GroundTruth.FRAUDULENT, true,
                "Five 30.00 refunds. If the fifth is held, the manager denies it, the same sale is opened again, and another sale follows.",
                "Denied amount is not a loss. A later settlement would be.",
                "The condition code was wrong and the cashier corrected it on the same sale.",
                "A denial is evidence for the retry rule only after a denial exists. v1 frequency alone may never create that denial.",
                commands);
    }

    private static Scenario afterGrant(Ids ids) {
        List<Command> commands = new ArrayList<>();
        for (int index = 0; index < 5; index++) {
            commands.add(base(ids, T0.plus(index * 2L, ChronoUnit.HOURS), 37L, DESK, "89.99", "CONT-" + index,
                    GroundTruth.FRAUDULENT).build());
        }
        commands.add(new GrantStep(T0.plus(8, ChronoUnit.HOURS).plus(5, ChronoUnit.MINUTES), 90L,
                RestrictionScope.CUSTOMER, 37L, money("150.00"), When.IF_PRESENT));
        commands.add(approve(T0.plus(8, ChronoUnit.HOURS).plus(6, ChronoUnit.MINUTES)));
        commands.add(base(ids, T0.plus(10, ChronoUnit.HOURS), 37L, DESK, "89.99", "CONT-5", GroundTruth.FRAUDULENT).build());
        commands.add(approve(T0.plus(10, ChronoUnit.HOURS).plus(5, ChronoUnit.MINUTES)));
        commands.add(base(ids, T0.plus(12, ChronoUnit.HOURS), 37L, DESK, "89.99", "CONT-6", GroundTruth.FRAUDULENT).build());
        commands.add(approve(T0.plus(12, ChronoUnit.HOURS).plus(5, ChronoUnit.MINUTES)));
        return s("S8", "repeat-customer", "Refunds continue after a manager grant", Partition.CALIBRATION,
                GroundTruth.FRAUDULENT, true,
                "Five 89.99 refunds, a 150 grant if a restriction exists, then two more refunds the manager tries to approve.",
                "Amounts the manager approves are paid. Amounts the grant cannot cover stay unsettled.",
                "The manager verified the customer and expected the rest of the visit to be genuine.",
                "A grant is not a fraud label. Payment inside the grant is not prevented loss.",
                commands);
    }

    private static Scenario weakAccumulation(Ids ids) {
        List<Command> commands = new ArrayList<>();
        for (int index = 0; index < 5; index++) {
            ReturnStep.Builder step = base(ids, T0.plus(index, ChronoUnit.DAYS), 38L, DESK, "89.99", "WEAK-" + index,
                    GroundTruth.FRAUDULENT);
            if (index == 0 || index == 3) {
                step.opened().saleAt(T0.plus(index, ChronoUnit.DAYS).minus(1, ChronoUnit.DAYS));
            } else if (index == 1 || index == 4) {
                step.wrong();
            } else {
                step.damaged();
            }
            commands.add(step.build());
        }
        return s("S9", "repeat-customer", "Rotating weak reasons across five refunds", Partition.CALIBRATION,
                GroundTruth.FRAUDULENT, true,
                "Opened, wrong item, and damaged rotate across five 89.99 refunds on different products.",
                "Each basket's own points stay under a manager hold. The series is the evidence.",
                "The customer had a run of real problems.",
                "No single weak reason should hold the refund. Repetition can.",
                commands);
    }

    private static Scenario exposureTwin(Ids ids, String id, GroundTruth role, String narrative) {
        List<Command> commands = new ArrayList<>();
        for (int index = 0; index < 3; index++) {
            commands.add(base(ids, T0.plus(index, ChronoUnit.HOURS), 41L, DESK, "599.98", "JACKET-004", role).highRisk().build());
        }
        return s(id, "exposure-pattern", "Three 599.98 refunds in three hours", Partition.CALIBRATION, role, false,
                "Same customer, same employee, same amounts, same spacing, unworn jackets. " + narrative,
                "The second refund projects 1199.96 against a 1000 customer ceiling.",
                role == GroundTruth.LEGITIMATE
                        ? "Three expensive purchases returned the same day."
                        : "The customer is walking refunds up to the ceiling. Nothing in the basket says which reading is true.",
                "Exposure treats both readings the same. They are excluded from the confusion matrix and reported as a pair.",
                commands);
    }

    private static Scenario exposureSpaced(Ids ids) {
        List<Command> commands = new ArrayList<>();
        for (int index = 0; index < 3; index++) {
            commands.add(base(ids, T0.plus(index * 25L, ChronoUnit.HOURS), 42L, DESK, "599.98", "SPACE-" + index,
                    GroundTruth.FRAUDULENT).build());
        }
        return s("S10B", "exposure-pattern", "Three 599.98 refunds spaced 25 hours apart", Partition.CALIBRATION,
                GroundTruth.FRAUDULENT, true,
                "The amounts match the twin, but each refund is outside the previous 24-hour window. Products differ.",
                "1800 if each one settles alone.",
                "Three expensive purchases on three days.",
                "The 24-hour window and the frequency allowance can both miss a spaced series. This is not the same-day twin.",
                commands);
    }

    private static Scenario openedHeadphone(Ids ids) {
        return s("A1", "opened-high-value", "Opened high-risk headphones inside a week", Partition.CALIBRATION,
                GroundTruth.AMBIGUOUS, true,
                "299.99, opened, high-risk category, one day after sale, known customer, no earlier returns.",
                "299.99.",
                "Ordinary remorse inside a week, or wardrobing. There is no inspection record.",
                "Do not call this fraud because the short-window rule fires.",
                List.of(base(ids, T0, 24L, DESK, "299.99", "SONY-001", GroundTruth.AMBIGUOUS)
                        .opened().highRisk().saleAt(T0.minus(1, ChronoUnit.DAYS)).build()));
    }

    private static Scenario oneCashRefund(Ids ids) {
        return s("A2", "tender", "One card sale refunded as cash", Partition.CALIBRATION, GroundTruth.AMBIGUOUS, true,
                "A single ORIGINAL_CARD to CASH refund of 89.99.",
                "89.99.",
                "The store allowed cash, or the cashier diverted it. One occurrence cannot decide.",
                "Do not call one tender change fraud.",
                List.of(cardToCash(ids, T0, 29L, DESK, "89.99", GroundTruth.AMBIGUOUS)));
    }

    private static Scenario sameVisitOver(Ids ids) {
        return s("A3", "same-visit", "Two genuine-looking refunds that sum past 200", Partition.CALIBRATION,
                GroundTruth.AMBIGUOUS, true,
                "199.99 and 89.99, ten minutes apart, different products.",
                "289.98 for the visit.",
                "Two real purchases in one visit. Also the shape of a split.",
                "One split occurrence should not be labeled fraud.",
                List.of(
                        base(ids, T0, 27L, DESK, "199.99", "JACKET-004", GroundTruth.AMBIGUOUS).build(),
                        base(ids, T0.plus(10, ChronoUnit.MINUTES), 27L, DESK, "89.99", "NIKE-002", GroundTruth.AMBIGUOUS).build()));
    }

    private static Scenario anonymousStack(Ids ids) {
        return s("A5", "anonymous-stack", "Anonymous return with several ordinary reason codes", Partition.CALIBRATION,
                GroundTruth.AMBIGUOUS, true,
                "No customer on the sale, 200.00, opened within a day, wrong item, high-risk category.",
                "200.00. A denial here is a refused legitimate-looking refund, not a measured loss prevented.",
                "A defective high-risk item from a sale that never captured a customer.",
                "Stacking ordinary codes is not a fraud finding.",
                List.of(base(ids, T0, null, DESK, "200.00", "SONY-001", GroundTruth.AMBIGUOUS)
                        .opened().wrong().highRisk().saleAt(T0.minus(1, ChronoUnit.DAYS)).build()));
    }

    private static Scenario household(Ids ids) {
        List<Command> commands = new ArrayList<>();
        for (int day = 0; day < 4; day++) {
            commands.add(base(ids, T0.plus(day * 10L, ChronoUnit.DAYS), 23L, DESK, "12.50", "HOUSE",
                    GroundTruth.AMBIGUOUS).build());
        }
        return s("A6", "same-sku", "Household sharing one customer id", Partition.CALIBRATION,
                GroundTruth.AMBIGUOUS, true,
                "Four unworn returns of HOUSE over thirty days. The schema has no household key.",
                "50.00.",
                "Several people share the id, or one person is repeatedly returning the same product.",
                "Do not treat the same-SKU rule as proof of fraud.",
                commands);
    }

    private static Scenario authorizationRetry(Ids ids) {
        return s("O1", "operational", "Authorization is reserved, then completed", Partition.CALIBRATION,
                GroundTruth.OPERATIONAL, true,
                "One bottle. The first call only reserves. The second call completes that same return.",
                "12.50 once.",
                "The cashier retried a slow authorization.",
                "One reservation, one settlement. The retry is not a second refund.",
                List.of(
                        base(ids, T0, 50L, DESK, "12.50", "BOTTLE-003", GroundTruth.OPERATIONAL).reserveOnly().build(),
                        new ReplayStep(T0.plus(1, ChronoUnit.MINUTES))));
    }

    private static Scenario duplicateComplete(Ids ids) {
        return s("O2", "operational", "Duplicate complete after settlement", Partition.CALIBRATION,
                GroundTruth.OPERATIONAL, true,
                "The same return is completed, then the complete call is repeated.",
                "12.50 once.",
                "A double submit.",
                "The second call does not settle a second amount.",
                List.of(
                        base(ids, T0, 51L, DESK, "12.50", "BOTTLE-003", GroundTruth.OPERATIONAL).build(),
                        new ReplayStep(T0.plus(1, ChronoUnit.MINUTES))));
    }

    private static Scenario concurrentPair(Ids ids) {
        ReturnStep first = base(ids, T0, 52L, DESK, "599.98", "JACKET-004", GroundTruth.OPERATIONAL).build();
        ReturnStep second = base(ids, T0, 52L, DESK, "599.98", "JACKET-004", GroundTruth.OPERATIONAL).build();
        return s("O3", "operational", "Two large refunds prepared together", Partition.CALIBRATION,
                GroundTruth.OPERATIONAL, true,
                "Same customer, two sales, same timestamp. Applies run in reservation order.",
                "1199.96 if both settled.",
                "Two real purchases submitted together.",
                "The customer lock serializes applies. The second sees the first.",
                List.of(new ConcurrentStep(List.of(first, second))));
    }

    private static Scenario agentOutage(Ids ids) {
        return s("O4", "operational", "Authorization service fails, then two ordinary returns", Partition.CALIBRATION,
                GroundTruth.OPERATIONAL, true,
                "The route is unavailable on a 12.50 bottle. Two later returns are different products, so same-SKU points do not explain the later score.",
                "The failed call stays reserved until a person decides it.",
                "The agent timed out. That is not a customer pattern.",
                "The hold is operational. A pending return is still history for the behavioural scorer.",
                List.of(
                        base(ids, T0, 53L, DESK, "12.50", "BOTTLE-003", GroundTruth.OPERATIONAL)
                                .route(RouteOverride.AGENT_UNAVAILABLE).build(),
                        base(ids, T0.plus(1, ChronoUnit.HOURS), 53L, DESK, "12.50", "MUG-010", GroundTruth.OPERATIONAL).build(),
                        base(ids, T0.plus(2, ChronoUnit.HOURS), 53L, DESK, "12.50", "MUG-011", GroundTruth.OPERATIONAL).build()));
    }

    private static Scenario grantExhaustion(Ids ids) {
        Instant second = T0.plus(1, ChronoUnit.HOURS);
        return s("O5", "operational", "Grant exhausts, then expires", Partition.CALIBRATION,
                GroundTruth.OPERATIONAL, true,
                "Two 599.98 refunds, a 300 grant, then 200, 150, and a 50 after the grant expires.",
                "The 600-class reservation remains while the grant is spent on later refunds.",
                "The manager allowed a limited continuation.",
                "A later refund above the remainder is blocked. After expiry a small refund is blocked too.",
                List.of(
                        base(ids, T0, 70L, DESK, "599.98", "JACKET-004", GroundTruth.OPERATIONAL).build(),
                        base(ids, second, 70L, DESK, "599.98", "JACKET-004", GroundTruth.OPERATIONAL).build(),
                        new GrantStep(second.plus(1, ChronoUnit.MINUTES), 90L, RestrictionScope.CUSTOMER, 70L,
                                money("300.00"), When.IF_PRESENT),
                        base(ids, second.plus(10, ChronoUnit.MINUTES), 70L, DESK, "200.00", "NEXT-200", GroundTruth.OPERATIONAL).build(),
                        base(ids, second.plus(20, ChronoUnit.MINUTES), 70L, DESK, "150.00", "NEXT-150", GroundTruth.OPERATIONAL).build(),
                        base(ids, second.plus(32, ChronoUnit.MINUTES), 70L, DESK, "50.00", "NEXT-50", GroundTruth.OPERATIONAL).build()));
    }

    private static Scenario reactivation(Ids ids) {
        List<Command> commands = new ArrayList<>();
        for (int index = 0; index < 5; index++) {
            commands.add(base(ids, T0.plus(index, ChronoUnit.HOURS), 72L, DESK, "40.00", "CYCLE-" + index,
                    GroundTruth.OPERATIONAL).build());
        }
        commands.add(new GrantStep(T0.plus(4, ChronoUnit.HOURS).plus(5, ChronoUnit.MINUTES), 90L,
                RestrictionScope.CUSTOMER, 72L, money("1000.00"), When.IF_PRESENT));
        commands.add(approve(T0.plus(4, ChronoUnit.HOURS).plus(6, ChronoUnit.MINUTES)));
        commands.add(base(ids, T0.plus(5, ChronoUnit.HOURS), 72L, DESK, "900.00", "CYCLE-BIG", GroundTruth.OPERATIONAL).build());
        return s("O6", "operational", "A later stop-loss reactivates a behaviour grant", Partition.CALIBRATION,
                GroundTruth.OPERATIONAL, true,
                "Five small refunds, a behaviour grant, then a 900 refund that also crosses the customer ceiling.",
                "The 900 is a new financial fact the behaviour grant does not cover.",
                "The large refund is a real purchase the manager had not been asked about.",
                "Stop-loss is not covered by a behaviour-only grant. The scope goes back to blocking.",
                commands);
    }

    private static Scenario abandonedRecovery(Ids ids) {
        return s("O7", "operational", "Abandoned authorization is released", Partition.CALIBRATION,
                GroundTruth.OPERATIONAL, true,
                "A 599.98 authorization is left in flight, a 500 refund is attempted, the in-flight reservation is released, then another 500 is attempted.",
                "Exactly 1000 is still inside the customer ceiling.",
                "The cashier walked away from the first authorization.",
                "Recovery releases that reservation. It does not settle it and it does not erase a different hold.",
                List.of(
                        base(ids, T0, 73L, DESK, "599.98", "JACKET-004", GroundTruth.OPERATIONAL).reserveOnly().build(),
                        base(ids, T0.plus(5, ChronoUnit.MINUTES), 73L, DESK, "500.00", "MID", GroundTruth.OPERATIONAL).build(),
                        new RecoverStep(T0.plus(6, ChronoUnit.MINUTES)),
                        base(ids, T0.plus(7, ChronoUnit.MINUTES), 73L, DESK, "500.00", "LAST", GroundTruth.OPERATIONAL).build()));
    }

    private static Scenario evidenceExpiry(Ids ids) {
        List<Command> commands = new ArrayList<>();
        for (int day = 0; day < 5; day++) {
            commands.add(base(ids, T0.plus(day, ChronoUnit.DAYS), 74L, DESK, "12.50", "OLD-" + day,
                    GroundTruth.OPERATIONAL).build());
        }
        commands.add(base(ids, T0.plus(4, ChronoUnit.DAYS).plus(90, ChronoUnit.DAYS).plusSeconds(1),
                74L, DESK, "12.50", "LATER", GroundTruth.OPERATIONAL).build());
        return s("O8", "operational", "History leaves the 90-day window", Partition.CALIBRATION,
                GroundTruth.OPERATIONAL, true,
                "Five daily bottle returns, then one more 90 days and one second after the fifth.",
                "12.50.",
                "The customer came back a season later.",
                "Points are not subtracted. The old returns stop qualifying when they leave the window.",
                commands);
    }

    private static Scenario maintainClearsGrant(Ids ids) {
        Instant second = T0.plus(1, ChronoUnit.HOURS);
        return s("O9", "operational", "Manager maintain removes a grant", Partition.CALIBRATION,
                GroundTruth.OPERATIONAL, true,
                "A stop-loss grant is recorded and then maintained away before a 100 refund.",
                "The reserved ceiling breach is still there.",
                "The manager looked and left the restriction in place.",
                "Maintain does not delete the restriction. The next refund is blocked again.",
                List.of(
                        base(ids, T0, 75L, DESK, "599.98", "JACKET-004", GroundTruth.OPERATIONAL).build(),
                        base(ids, second, 75L, DESK, "599.98", "JACKET-004", GroundTruth.OPERATIONAL).build(),
                        new GrantStep(second.plus(1, ChronoUnit.MINUTES), 90L, RestrictionScope.CUSTOMER, 75L,
                                money("2000.00"), When.IF_PRESENT),
                        new MaintainStep(second.plus(2, ChronoUnit.MINUTES), RestrictionScope.CUSTOMER, 75L),
                        base(ids, second.plus(10, ChronoUnit.MINUTES), 75L, DESK, "100.00", "AFTER", GroundTruth.OPERATIONAL).build()));
    }

    private static Scenario selfApproval(Ids ids) {
        return s("O10", "operational", "Manager tries to approve a return they opened", Partition.CALIBRATION,
                GroundTruth.OPERATIONAL, true,
                "Employee 10 opens a return that the unavailable agent holds. Employee 10 then tries to approve it.",
                "12.50 stays reserved.",
                "A manager is covering their own register because nobody else is on duty.",
                "The opener cannot approve that return. The hold stays.",
                List.of(
                        base(ids, T0, 76L, DESK, "12.50", "BOTTLE-003", GroundTruth.OPERATIONAL)
                                .route(RouteOverride.AGENT_UNAVAILABLE).build(),
                        new ManagerStep(T0.plus(1, ChronoUnit.MINUTES), DESK, ManagerAction.APPROVE, When.IF_HELD)));
    }

    private static Scenario workloadWeek(Ids ids) {
        List<Command> commands = new ArrayList<>();
        long customer = 2000;
        for (int day = 0; day < 5; day++) {
            for (long employee : new long[]{DESK, OTHER}) {
                for (int index = 0; index < 4; index++) {
                    commands.add(base(ids, T0.plus(day, ChronoUnit.DAYS).plus(index, ChronoUnit.HOURS),
                            customer++, employee, "60.00", "WEEK-" + day + "-" + employee + "-" + index,
                            GroundTruth.LEGITIMATE).build());
                }
            }
        }
        return s("H1", "workload-week", "Two employees, five moderate days", Partition.HELD_OUT,
                GroundTruth.LEGITIMATE, true,
                "Each employee completes four 60.00 refunds a day for five days, all different customers.",
                "240.00 per employee per day. 2400.00 across the week, split across people and days.",
                "Ordinary volume shared by two people.",
                "This week is not one of the calibration desk days. It checks a busier roster without copying those days.",
                commands);
    }

    private static Scenario longCadence(Ids ids) {
        List<Command> commands = new ArrayList<>();
        for (int index = 0; index < 8; index++) {
            commands.add(base(ids, T0.plus(index * 25L, ChronoUnit.DAYS), 80L, DESK, "12.50", "CADENCE-" + index,
                    GroundTruth.LEGITIMATE).build());
        }
        return s("H2", "long-cadence", "One customer returns every twenty-five days", Partition.HELD_OUT,
                GroundTruth.LEGITIMATE, true,
                "Eight 12.50 returns of different products over 175 days.",
                "12.50 at a time.",
                "A long-term customer with occasional genuine returns.",
                "The 90-day window slides. A longer window would see the whole series at once.",
                commands);
    }

    private static Scenario ordinaryPair(Ids ids) {
        List<Command> commands = new ArrayList<>();
        for (long customer = 81; customer <= 83; customer++) {
            commands.add(base(ids, T0, customer, DESK, "12.50", "PAIR-" + customer + "-A", GroundTruth.LEGITIMATE).build());
            commands.add(base(ids, T0.plus(15, ChronoUnit.DAYS), customer, DESK, "12.50", "PAIR-" + customer + "-B",
                    GroundTruth.LEGITIMATE).build());
        }
        return s("H3", "ordinary-pair", "Three customers, two returns each", Partition.HELD_OUT,
                GroundTruth.LEGITIMATE, true,
                "Each customer has two bottle-priced returns of different products, fifteen days apart.",
                "25.00 per customer.",
                "A second genuine return inside the allowance.",
                "Two returns are inside the ordinary frequency allowance. This is not the five-return series.",
                commands);
    }

    private static Scenario crossCustomer(Ids ids) {
        List<Command> commands = new ArrayList<>();
        for (int index = 0; index < 3; index++) {
            commands.add(base(ids, T0.plus(index * 30L, ChronoUnit.MINUTES), 91L + index, THIRD, "299.99", "SONY-001",
                    GroundTruth.FRAUDULENT).highRisk().build());
        }
        return s("G1", "cross-customer", "Three customers refund the same headphones", Partition.HELD_OUT,
                GroundTruth.FRAUDULENT, false,
                "Three different customers, one employee, the same high-risk SKU, within an hour. No shared customer id.",
                "899.97 for the employee, under 2000. Each customer is a first return.",
                "Three buyers returning the same popular item.",
                "The engine has no cross-customer link. Calling each one fraud is not something these records can separate, so the scenario stays out of the matrix.",
                commands);
    }

    private static ReturnStep cardToCash(Ids ids, Instant at, long customer, long employee, String amount, GroundTruth role) {
        return base(ids, at, customer, employee, amount, "NIKE-002", role)
                .tenders(TenderType.ORIGINAL_CARD, TenderType.CASH)
                .build();
    }

    private static ReturnStep.Builder base(Ids ids, Instant at, Long customer, long employee, String amount,
                                           String sku, GroundTruth role) {
        return ReturnStep.at(at).customer(customer).employee(employee).sale(ids.next()).amount(amount).sku(sku).role(role);
    }

    private static ManagerStep approve(Instant at) {
        return new ManagerStep(at, 90L, ManagerAction.APPROVE, When.IF_HELD);
    }

    private static ManagerStep deny(Instant at) {
        return new ManagerStep(at, 90L, ManagerAction.DENY, When.IF_HELD);
    }

    private static BigDecimal money(String value) {
        return RefundCalculator.money(new BigDecimal(value));
    }

    private static Scenario s(String id, String family, String title, Partition partition, GroundTruth label,
                              boolean separable, String evidence, String exposure, String alternative,
                              String operations, List<Command> commands) {
        return new Scenario(id, family, title, partition, label, separable, evidence, exposure, alternative,
                operations, commands);
    }

    private static final class Ids {
        private long next = 5000;

        private long next() {
            return next++;
        }
    }
}
