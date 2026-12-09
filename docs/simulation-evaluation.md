# RETURNA Phase 7.1: simulation validation and tender-divergence review

**Status: validation evidence from a synthetic study.** It is not a production fraud rate, and it is not the test catalogue. How the suite is organized is [Testing](testing.md). The figures below were recorded by that study. The calibration matrices match `target/simulation-report.md` from the successful suite recorded there. Regenerating them rewrites that file. This file is the narrative that was kept.

These figures are synthetic labels on activity the return API can represent. A behavioural score is not a probability of fraud. A manager approval is not a legitimacy label. A hold is not a confirmed fraud event. Nothing in this document is a measured production fraud rate.

The shipped policy is unchanged. `application.properties` still has behaviour enforcement `shadow`, restriction enforcement `off`, customer ceiling `1000.00`, employee ceiling `2000.00`, tender base `12`, and policy `returna-behaviour-v1.1`. The tender-base-20 candidate is not applied. Phase 8 did not change these parameters. See [security review](security-review.md).

## 1. Verified defects and corrections

The harness still lives in test sources and calls the production scorers. Two measurement defects were real. Both are corrected in the harness. No production class, weight, ceiling, or enforcement flag was changed.

**Shadow scores were taken at decision time.** Production decides a shadow return without a behavioural score, then `BehaviourShadowService` scores it after the return is completed, held, or denied. Cashier velocity counts completed returns only, so a return that has just settled is in the stored shadow score and was missing from the harness score. The decision was already correct, because shadow does not hold on the score. The harness now records the post-completion score and still ignores it for the shadow decision. On five same-day 12.50 completions the enforced employee score of the fifth return is 0 and the stored shadow score is 4. Both approve.

**Persistent restrictions were scored as if the guard did not exist.** Production calls `RestrictionGuard` before a return is created and again before reserve and scoring. An active restriction, an expired grant, or a grant smaller than the refund never reaches `RefundDecisionService`. The harness scored those attempts and then held them, so they entered the confusion matrix as detections. The harness now records them as `BLOCKED_BEFORE_SCORE`, does not take stock, and does not score them. A grant that still covers the amount is scored, and a behaviour grant that does not cover a later stop-loss still reactivates inside that scored decision.

Quantity rejection of S7's retry was already implemented. It is a real execution difference, not a bad sum. What was wrong was comparing profiles as if those unequal evaluated sets were one population.

## 2. Why the counts and the amounts differed

Every profile is given the same 111 separable labelled attempts on the calibration partition. The attempted labelled-fraud amount is 7139.57 in every profile.

| Profile | Evaluated attempts | Fraud evaluated | Fraud not evaluated | Why |
| --- | --- | --- | --- | --- |
| Current shadow, both legacy profiles | 110 | 7109.57 | 30.00 quantity rejection | S7's fifth return settles, so the retry of that sale has no stock |
| Both enforced behaviour profiles | 111 | 7139.57 | none | S7's fifth return is held and denied, the sale is released, and the 30.00 retry is scored |
| Restrictions | 100 | 6299.62 | 839.95 blocked fraud, plus 337.49 blocked legitimate | Later attempts never reach the scorer |

7109.57 + 30.00 = 7139.57. The old 47-versus-48 fraud count is that one retry. Shadow and legacy have 47 scored separable fraud returns. Enforced behaviour has 48. The matrices were being compared on different denominators.

The 839.95 blocked under restrictions is also labelled fraud, and it is unpaid, but it is not a true positive. It is S4's third and fourth jacket refunds (399.98), S6's fourth card-to-cash refund (199.99), S7's retry and the following sale (60.00), and S8's sixth and seventh refunds (179.98). The 337.49 blocked legitimate amount is L8B's eighth headphone refund (299.99), L3's fifth defect return (12.50), S1's later bottle (12.50), and S5's later bottle (12.50).

Fraud settled plus fraud unsettled is only the evaluated amount. It is not the attempted amount.

## 3. Production-behaviour parity

Targeted API runs, not a rebuilt simulator:

- Five 10.00 returns under shadow all complete. The fifth decision is `APPROVE`, mode `SHADOW`, `behaviourApplied=false`, and the decision row has no customer score. The shadow evaluation stored after completion has customer score 40 and employee score 4. The harness `CURRENT_SHADOW` sequence produces the same outcome, the same scores, and a settled reservation.
- With behaviour and restrictions both enforced, four 10.00 returns complete, the fifth is `PENDING_MANAGER` and has a decision, and opening another return for that customer returns `409 SCOPE_RESTRICTED`. The decision count does not increase. The harness records the sixth attempt as blocked, with reason `SCOPE_RESTRICTED`, and does not score it.

Checked against the service lifecycle and left as they were, because the harness already followed them once the two defects above were fixed:

- The enforced score is computed while the return is a candidate, which is what `RefundDecisionService` does.
- Reserve happens before the decision. A denial releases the reservation. An approval settles it. A manager approval settles one held return and consumes grant budget. A manager denial releases the reservation and does not clear a restriction.
- A route denial stays a denial. An agent-outage route hold is not a behaviour decision. The opener cannot approve their own hold.
- A grant that cannot cover the amount, or that has expired, never reaches scoring. A live behaviour grant that does not cover a new stop-loss is scored and reactivates the restriction.

## 4. Independent tender validation

`TenderValidationCatalog` is not part of `ScenarioCatalog` and was not used to choose the candidate. Pairs marked inseparable are the same baskets with two narratives. They stay out of the confusion matrix. On the separable validation returns, tender base 12 and tender base 20 produce the same matrix: TP 1, FP 0, TN 15, FN 4. Precision 1.0000, recall 0.2000, false-positive rate 0.0000, F1 0.3333. The one true positive is the fifth refund of a frequency series. Tender base does not move it. Fraud unsettled is 40.00 either way. Legitimate unsettled is 0.00.

Where the candidate does change a decision, the records do not say which narrative is true:

| Pattern | Base 12 | Base 20 |
| --- | --- | --- |
| One card-to-cash refund, any of 12.50, 89.99, 350.00 | Approve, employee 12 | Approve, employee 20 |
| Two quiet card-to-cash refunds inside seven days, different customers | Both approve, second employee score 32 | Second held, employee 44, 55.00 unsettled unless a manager approves |
| The same pair exactly seven days apart | Same as the quiet pair. The window is inclusive | Same hold |
| The same pair seven days and one second apart | Both approve, each score 12 | Both approve, each score 20 |
| Three quiet card-to-cash refunds, one day apart | Third held at employee 48. First 75.00 settles | Second and third held. First 30.00 settles |
| Three ordinary refunds, then one card-to-cash, customer score 22 | Approve, employee 12 | Hold. Employee 20 and customer 22 are both elevated, so the recommendation is a manager review |
| Two employees, one card-to-cash each | Both approve | Both approve |
| Five ordinary refunds, then one card-to-cash on a busy desk | Approve, employee 16 | Approve, employee 24 |
| Two 600.00 card-to-cash refunds, one customer | Second held by the 1000 ceiling | Second held by the ceiling. Tender score is not the reason |
| Card refunded to the original card, or cash refunded as cash | Approve, no tender points | Approve, no tender points |

A manager who approves the base-20 hold on the quiet pair settles the 55.00. That is detection without prevention. A manager who denies it leaves 55.00 unpaid. The same denial refuses the legitimate reading of those records.

## 5. Corrected policy comparison

As executed, on the separable calibration returns. These denominators are not the same population.

| Profile | TP | FP | TN | FN | Precision | Recall | FPR | F1 | Fraud settled | Fraud unsettled | Legitimate unsettled |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Current shadow | 0 | 2 | 61 | 47 | 0.0000 | 0.0000 | 0.0317 | 0.0000 | 7109.57 | 0.00 | 599.98 |
| Legacy, no exposure baseline | 7 | 2 | 61 | 40 | 0.7778 | 0.1489 | 0.0317 | 0.2500 | 5749.63 | 1359.94 | 12.50 |
| Legacy with exposure | 7 | 4 | 59 | 40 | 0.6364 | 0.1489 | 0.0635 | 0.2414 | 5749.63 | 1359.94 | 612.48 |
| Behaviour, no exposure baseline | 16 | 5 | 58 | 32 | 0.7619 | 0.3333 | 0.0794 | 0.4638 | 5399.66 | 1739.91 | 50.00 |
| Behaviour and exposure | 16 | 7 | 56 | 32 | 0.6957 | 0.3333 | 0.1111 | 0.4507 | 5399.66 | 1739.91 | 649.98 |
| Restrictions | 9 | 3 | 56 | 32 | 0.7500 | 0.2195 | 0.0508 | 0.3396 | 5219.68 | 1079.94 | 324.99 |

The comparable set, dropping only the S7 retry so every non-restriction profile is scored on the same 7109.57 of fraud:

| Profile | TP | FP | TN | FN | Precision | Recall | FPR | F1 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Current shadow | 0 | 2 | 61 | 47 | 0.0000 | 0.0000 | 0.0317 | 0.0000 |
| Legacy, no exposure baseline | 7 | 2 | 61 | 40 | 0.7778 | 0.1489 | 0.0317 | 0.2500 |
| Legacy with exposure | 7 | 4 | 59 | 40 | 0.6364 | 0.1489 | 0.0635 | 0.2414 |
| Behaviour, no exposure baseline | 15 | 5 | 58 | 32 | 0.7500 | 0.3191 | 0.0794 | 0.4478 |
| Behaviour and exposure | 15 | 7 | 56 | 32 | 0.6818 | 0.3191 | 0.1111 | 0.4348 |

The extra true positive in the as-executed behaviour rows is the 30.00 retry. It exists only because the fifth refund was denied. It is not evidence the other profiles missed a return they scored.

On the returns every profile, including restrictions, actually scores, behaviour-and-exposure and restrictions match: TP 9, FP 3, TN 56, FN 32. Recall 0.2195, false-positive rate 0.0508. Restrictions do not detect more fraud than behaviour. They stop later attempts from being opened. Evaluated fraud unsettled under restrictions is 1079.94. Blocked fraud, reported separately, is 839.95. Evaluated legitimate unsettled is 324.99, of which 12.50 is L7's defect return: the manager approval has no grant, so the already-scored hold stays unpaid. Blocked legitimate amount, reported separately, is 337.49.

Held-out H1, H2, and H3 remain 54 approved legitimate returns under every profile. G1 stays excluded.

Initial detection and final payment are different. Under behaviour and exposure, S8's fifth, sixth, and seventh refunds are held and then approved. They are true positives and they are paid. Under restrictions the sixth and seventh never reach the scorer; the grant covers the fifth only.

## 6. Tender-divergence candidate

On the calibration set, with behaviour and exposure enforced, base 20 still moves the matrix from 16/7/56/32 to 19/7/56/29. Precision 0.7308, recall 0.3958, false-positive rate 0.1111, F1 0.5135. Fraud unsettled rises from 1739.91 to 2119.88. Fraud settled falls from 5399.66 to 5019.69. Legitimate unsettled stays 649.98. That is the same calibration result as Phase 7. It is not confirmed by the independent set.

The independent separable matrix does not move. Every decision the candidate changes is an inseparable pair:

- The second in-window card-to-cash refund goes from employee 32, approved, to employee 44, held. S5C in the calibration catalogue is this shape. So is a quiet week in which the store allowed two cash refunds.
- One card-to-cash refund on a customer who is already elevated (score 22) but under 40 goes from an approval to a hold, because two elevated bands become a manager recommendation. The calibration sweep did not contain this case. Base 12 leaves the employee at 12, which is not elevated, so the customer elevation stands alone and the refund is approved.
- The third in-window divergence is already held at base 12, at employee 48. Base 20 holds one return earlier. It does not see a pattern base 12 can never see.
- Past the seven-day window, both bases approve. S5B remains paid under both.
- One divergence, a busy desk with a single divergence, and a split across two employees stay approved under both.

The candidate does nothing while enforcement stays shadow. The original held-out partition still has no tender series.

## 7. Financial and operational trade-offs

On the calibration catalogue, under enforced behaviour and exposure, comparable fraud unsettled is the as-executed 1739.91 minus the 30.00 retry that only this profile scores, if the comparison is against shadow. The 1739.91 itself includes scripted holds, not confirmed loss. Legitimate unsettled is 649.98, of which 599.98 is the employee ceiling on L8B and 50.00 is four 12.50 history or tender holds.

Base 20, on that same calibration execution, leaves an additional 379.97 of labelled fraud unsettled and no additional separable legitimate amount. The independent quiet pair shows the other side of that 379.97: the newly held return is 55.00 that a legitimate reading would also have paid. If the manager approves, the 55.00 is paid anyway and the operation has spent a review. If the manager denies, a legitimate refund is refused.

Restrictions add unpaid money by refusing work, not by scoring it better. They also block L7's legitimate defect approval when nobody has granted the scope. Manager approvals in the calibration scripts remain an operational act. They are not a fraud label. A blocked or held return is not a confirmed fraud event.

## 8. Recommendation

Defer the tender-base change. Leave the shipped base at 12.

The calibration gain is real on that catalogue and unsupported once the missing legitimate shape is included. The independent set cannot separate the returns base 20 would newly hold from returns base 12 correctly pays. There is no measured production fraud rate behind either number. Approving base 20 for a future policy version would treat an indistinguishable pattern as fraud. Retaining 12 is the current shipped behaviour; it is not a finding that 12 is the right long-term value. The decision waits on evidence the return records do not carry.

Do not turn behaviour enforcement on, and do not turn restriction enforcement on, from this study. Thresholds, frequency, history cap, split base, ceilings, and the other weights stay where Phase 7 left them. No new fraud rule is proposed.

## 9. Tests

Before this phase the suite was 270 tests, 0 failures, 0 errors, 0 skipped.

After this phase the suite is 276 tests, 0 failures, 0 errors, 0 skipped. The six new tests cover the equal attempted fraud amount, the 30.00 quantity rejection, the common evaluated amount, S8's two blocked refunds, S1's blocked bottle, the shadow velocity score of 4 against the enforced score of 0, the quiet-pair scores 32 and 44, manager approval versus denial on that pair, separation of the validation catalogue from the calibration catalogue, and two API parity cases: shadow post-completion scores, and a restriction that returns `409` before a new decision exists.

`./mvnw -Dtest=SimulationHarnessTest,SimulationStudyTest test` rewrites `target/simulation-report.md`.

## 10. Remaining limitations and Phase 8

Still undetected, or detected too late, for reasons that are properties of the records or the existing policy:

- Insufficient evidence: S5B and any tender series spaced past seven days; S10B's three isolated high-value refunds; G1, because nothing links customers; a diversion split across two employees.
- Existing policy, not a measurement error: S5C's second return scores 32 and settles; S3 lets 899.97 settle before the fourth return; S4 lets the first 199.99 settle; S1 lets 359.96 settle before the fifth return. v1 still holds the repeated high-value SKU earlier. That difference is left as it is.
- Unvalidated weights: several sensitivity rows do not move this catalogue. That is not a reason to add a rule, and it is not a reason to retune a weight that has no legitimate counterpart in the set.
- Window expiry: the 90-day history window and the 7-day tender window drop older events. Lengthening history to 180 days holds H2. A 14-day tender window still does not hold S5B.
- Indistinguishable activity: L9 and S10; the quiet two-refund and three-refund tender pairs; one card-to-cash refund; a single divergence on a busy desk; two 600.00 refunds that the ceiling holds either way.
- Manager-authorized settlement: a held fraud return that a manager approves is detected and paid. S8 is the calibration example. `TV-M-APPROVE-F` is the validation example.

Evidence that would be required before those gaps could shrink, and that this API does not have: a drawer or till event, a second tender token, an inspection result, a blind-return flag, a price-override flag, or a household key. None of those is invented here.

The study is internally consistent enough to stop. It is not a production accuracy measurement, and it is not a basis for turning enforcement on. Phase 8 finished afterward and did not change these parameters, ceilings, or enforcement defaults. See [security review](security-review.md). The shipped file stays behaviour `shadow` and restrictions `off`. The [demo profile](configuration.md#demonstration-profile) is a separate file and is the run that turns both switches on.
