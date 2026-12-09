# Testing

Automated tests check that the POS implements the rules it claims. They do not measure how often those rules would catch fraud in a store. The synthetic study in [Simulation evaluation](simulation-evaluation.md) is a separate comparison of scripted labels. A true positive in that study is a scripted fraud label that the policy held or blocked. It is not a confirmed loss.

`./mvnw test` with Java 21 completed with 337 tests, 0 failures, 0 errors, and 0 skipped, across 71 Surefire files. That is the report set under `target/surefire-reports` from that pass. The previous blind-return baseline was 324 tests across 68 files. The earlier notes recorded 299, then Phase 7.1 at 276 and Phase 8 at 284.

## How the suite is organized

Java 21, JUnit 5, Spring Boot test, MockMvc. One Maven reactor builds PosSim. The Returna agent sources are added as test sources by `build-helper-maven-plugin`, so `./mvnw test` from the repository root runs the agent tests as well. The agent can also be started on its own with `./mvnw -f returna-agent/pom.xml`.

`src/test/resources/application-test.properties` sets `possim.durability.allow-ephemeral-enforcement=true`. That file is not packaged. Tests that turn enforcement on use an in-memory H2 URL and that opt-in. They are allowed to lose rows on exit. A durability test that needs a file database says so in the test rather than pretending the default memory database survived.

| Area | Location | What it locks |
| --- | --- | --- |
| Decision order | `service/decision/RefundDecisionEngineTest` | Route denial stays a denial. Exposure and enforced behaviour hold. Shadow does not. |
| Behaviour arithmetic | `service/behaviour/BehaviourMathTest` | Indicators, caps, bands, and the step-up between scopes |
| Exposure arithmetic | `service/exposure/ExposureMathTest` | Equal to the limit settles. One cent over does not. |
| Restriction rules | `service/restriction/*Test` | Triggers, grant coverage, and the override that may settle inside a grant |
| Return workflow | `web/returns/ReturnWorkflowTest` | Open, edit, tender, complete, and the `501` stubs |
| Blind returns | `web/returns/BlindReturnTest`, `BlindReturnRestrictionTest`, `BlindReturnConcurrencyTest` | Existing-customer create, catalogue pricing, store-credit tender, manager review, exposure, restrictions, and concurrency |
| Returning customer | `web/returns/CustomerAssociationTest`, `CustomerAssociationConcurrencyTest` | Associate, change, and clear an existing customer without moving the purchaser, the price, or the exposure |
| Returning-customer grants | `web/restriction/ReturningCustomerGrantTest`, `ReturningCustomerGrantConcurrencyTest` | Settlement consumes that grant once. A hold, a denial, and an over-capacity refund do not. |
| Authorization route | `web/authorization/*`, `authorization/returna/*` | Local approval, agent correlation, timeout, stale id |
| Exposure through HTTP | `web/exposure/*` | Ceilings, concurrency, failure, durability, the route |
| Behaviour through HTTP | `web/behaviour/*` | Shadow storage, isolation, binding, evaluation failure |
| Decisions through HTTP | `web/decision/*` | Shadow versus enforce, and the route |
| Restrictions through HTTP | `web/restriction/*` | Off versus enforce, grants, replay of a grant, recovery, concurrency |
| Activity | `web/activity/*`, `service/activity/*` | Append, dedup, concurrency |
| Identity | `web/identity/AuthFlowTest`, `FrontendConnectivityTest`, `DevOriginCorsTest` | Login, CSRF, the CSRF response header, and the closed CORS list |
| Customers | `web/identity/CustomerLookupTest` | Search, profile, purchase history, activity, and the reads that must not authorize a refund |
| POS events | `web/posevent/PosEventIngestionTest`, `service/posevent/PosEventCatalogTest` | Batch storage, duplicates, and catalog coverage. A stored event does not settle a return. |
| Startup guards | `config/DeploymentGuardTest`, `config/DemoProfileTest` | Memory plus enforcement is refused. The demo profile is the file that turns enforcement on. |
| Agent | `returna-agent/src/test` | `returna-policy-v1` and the token filter |
| Simulation | `simulation/*` | The harness calls the production scorers. It is not a second policy. |

Web tests use `@SpringBootTest` and MockMvc. They do not start the agent process. The Returna route tests stub the HTTP response. A parity test compares a short API sequence with the harness so the harness does not drift from `RefundDecisionService`.

## What a passing test means

- Refund math uses the sale-line price and half-up to two decimals.
- A reservation is claimed before the route, and a denial or a quantity failure releases it.
- An amount equal to a ceiling settles. A greater projection holds.
- Shadow stores a score and does not hold on it. Enforce can hold the current return.
- Restrictions off do not write a restriction row. Restrictions on block the operations listed in [Restrictions](restrictions.md).
- The opener cannot approve their own hold and cannot authorize their own employee restriction.
- An agent timeout or a mismatched id holds the return. It does not approve it.
- A manager recovery cancels `PENDING_AUTHORIZATION` only.
- The demo profile does not change `application.properties`.

## Concurrency, recovery, and failure

These are implemented as tests, not as production drills:

| Test | Situation |
| --- | --- |
| `FinancialExposureConcurrencyTest` | Two refunds that share a subject |
| `ActivityEventConcurrencyTest` | Concurrent activity appends |
| `RestrictionConcurrencyTest`, `AuthorizationConcurrencyTest` | Restriction writes and grants beside settlement |
| `AuthorizationRecoveryTest` | Abandoned `PENDING_AUTHORIZATION`, and the paths that must stay 409 |
| `AuthorizationReplayTest` | A repeated grant does not increase the remaining amount |
| `AuthorizationDurabilityTest`, `RestrictionDurabilityTest`, `FinancialExposureDurabilityTest` | Rows that are required to survive a restart use a store that can survive it |
| `BehaviourFailureTest`, `FinancialExposureFailureTest`, `ReturnaOutageTest` | Evaluation, exposure, and agent failures leave the return retryable or held, and do not settle it |
| `StaleReturnAuthorizationTest` | A version change between prepare and apply is 409 |

A test name that does not mention durability is not evidence that in-memory H2 kept the row.

## Simulation

`SimulationHarness` builds labelled attempts and calls the production scorers. `ScenarioCatalog` is the calibration set. `TenderValidationCatalog` is a separate set and was not used to choose the tender-base candidate. Inseparable pairs, the same basket with two narratives, stay out of the confusion matrix.

`./mvnw -Dtest=SimulationHarnessTest,SimulationStudyTest test` rewrites `target/simulation-report.md`. That file is build output. The narrative and the recorded matrices are [Simulation evaluation](simulation-evaluation.md). The calibration matrices in that narrative match the report produced by the 299-test run. Current shadow on the calibration partition remains 0 true positives, 2 false positives, 61 true negatives, 47 false negatives, and 7109.57 fraud settled.

The study left tender base at 12 and left both enforcement switches off. Those are policy decisions recorded there, not test assertions that fraud detection is effective.

## Known gaps in validation

- No test speaks to a real processor, a real drawer, or a second store.
- The agent and the POS are not started as two processes in the suite. The HTTP client is stubbed or the agent classes are called in-process.
- POS event tests store the catalog. They do not show that a stored event changes a score.
- The Phase 8 note's 284 tests is that note's result. The last successful suite is 299. Re-run `./mvnw test` after a later change.
- A green suite does not justify turning `possim.behaviour.enforcement` or `possim.restriction.enforcement` on in the shipped file.
