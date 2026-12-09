# RETURNA documentation

PosSim is the retail POS backend. The Returna agent is an optional stateless scorer. This index is the map. The source, `application.properties`, and the tests take precedence over every document here.

Shipped defaults: in-memory H2, behaviour `shadow`, restrictions `off`, authorization route `local`.

Verified baseline: commit `822eb42ce570ac8b2771dd3cf29d45499c3f8a24` (`feat: add POS event ingestion and frontend connectivity`), which contains `68aa09c66a2407e2e05832ac621e419531275074`. Schema checks used H2 2.4.240. `./mvnw test` on Java 21 completed with 299 tests, 0 failures, 0 errors, and 0 skipped.

## Authoritative technical reference

Read these to understand, run, integrate, and maintain the system as it exists.

| Document | What it covers |
| --- | --- |
| [README](../README.md) | How to build, start, and where the defaults sit |
| [Configuration](configuration.md) | Properties, profiles, accounts, and seed data |
| [Architecture](architecture.md) | Components, the authorization route, and the agent |
| [Risk and decision engine](risk-engine.md) | Behaviour policy `returna-behaviour-v1.1`, exposure, and decision order |
| [Restrictions](restrictions.md) | Persistent scope restrictions and manager grants |
| [Workflows](workflows.md) | Return, review, restriction, and recovery sequences |
| [Persistence](persistence.md) | Schema, locks, transactions, and what survives a restart |
| [API](api/README.md) | HTTP routes, including stubs that return `501` |
| [POS events](api/pos-events.md) | Client-reported register events. Storage is not a refund decision. |
| [Frontend integration](api/frontend-integration.md) | Cashier sequence and error contract |
| [Authentication](api/authentication.md) | Session, HTTP Basic, and CSRF |
| [Errors](api/errors.md) | HTTP bodies |
| [Security](security.md) | Trust boundaries and current limitations |
| [Testing](testing.md) | What the suite verifies, and what it does not |
| [Limitations](limitations.md) | Gaps, debt, and documentation disagreements |

## Historical development documents

These record a phase or a design. They are not the specification of the running system.

| Document | What it is |
| --- | --- |
| [Fraud risk engine design](fraud-risk-engine.md) | Design notes. Later sections describe a `returna-policy-v2` and scope machine that were not built. The implemented engine is [Risk and decision engine](risk-engine.md). |
| [Security review](security-review.md) | Phase 8 hardening record. The standing description is [Security](security.md). |
| [Simulation evaluation](simulation-evaluation.md) | Phase 7.1 synthetic study. Figures are labels on scripted activity, not a measured fraud rate. |

## Domain knowledge

Patterns a reviewer might look for. Matching a pattern is not a finding of fraud, and it is not a rule the POS currently applies.

| Document | What it is |
| --- | --- |
| [Fraud cases](fraud-cases.md) | Return-fraud patterns, including cases the backend cannot see |
| [Frontend events](api/frontend-events.md) | Cashier-event catalog and an Xstore comparison. The POS stores the batch. It does not score it. |
| [Frontend event tables](api/frontend-event-schema.md) | Column layout for `pos_event` and its child tables. The client field `sequence` is column `event_sequence`. |

## Testing and validation evidence

| Document | What it is |
| --- | --- |
| [Testing](testing.md) | How tests are organized |
| [Simulation evaluation](simulation-evaluation.md) | Recorded synthetic comparison. Re-run the harness to regenerate `target/simulation-report.md`. |

## Where a change belongs

| If you are changing | Start here |
| --- | --- |
| A route, status, or error body | [API](api/README.md), then the controller and service |
| A score, ceiling, or hold | [Risk and decision engine](risk-engine.md) and `BehaviourPolicy`, `ExposurePolicy`, `RefundDecisionEngine` |
| A restriction or grant | [Restrictions](restrictions.md) |
| A table or lock | [Persistence](persistence.md) |
| A profile or default | [Configuration](configuration.md). Do not turn enforcement on in `application.properties`. |
