# Known limitations

These are properties of the tree as it is. They are not a backlog disguised as implemented behaviour.

## Deployment

- The default database is in-memory H2. Process exit drops sales, refunds, holds, and restrictions.
- The only durable options in the repository are H2 files: `./data/possim` and `./data/demo-possim`. There is no migration framework. `ddl-auto` is `update`.
- Turning behaviour or restriction enforcement on against `jdbc:h2:mem:` refuses to start unless `possim.durability.allow-ephemeral-enforcement=true`. That flag is for tests. A pilot uses the `durable` or `demo` profile.
- Cookies are not `Secure`. The H2 console is enabled, localhost-only, and requires an employee session. The JDBC password in `application.properties` is `sa` / `possim`.
- Dev accounts `cashier` and `manager` share `dev-password` and are rewritten on every `dev` startup.
- There is no container, process supervisor, or backup procedure in the repository.

## Product surface

- Customer search, profile, purchase history, customer transactions, and customer activity are reads. `POST` and `PATCH` customer routes, `POST /api/v1/returns/evaluate`, return cancel, price-limit lookup, and `GET /api/v1/health` answer `501` after authentication. `PATCH /api/v1/returns/{returnId}` associates an existing returning customer and does not create one.
- Sales are not created through the API. The `dev` loader inserts three completed sales.
- `TransactionStatus.APPROVED` is unused. `CANCELLED` is used only by manager recovery of `PENDING_AUTHORIZATION`.
- There is no drawer, till, post-void, processor, card token, or offline queue.
- `POST /api/v1/pos-events` stores the catalog as client-reported evidence. It does not score risk, settle a refund, change a price, grant an approval, open a blind return, or associate a returning customer. Price overrides and manual discounts are still unimplemented. Customer lookup is a read and is specified in [Customers](api/customers.md). Associating an existing customer on a receipt return is [return patch](api/returns.md#patch-apiv1returnsreturnid). Blind returns are [returns](api/returns.md#blind-return). See [POS capability gaps](api/pos-capability-gaps.md).
- A receipt return stores the sale's store and register. A blind return stores the workstation `storeId` and `registerId` from create. `occurredAt` is the open time. `settledAt` is the settlement time. Exposure uses `settledAt`. Behaviour windows use the authorization or denial activity time.
- Blind refunds are store credit only. There is no cash or original-card blind tender in this phase. Catalogue reference pricing is not a verified purchase price. Customer create stays `501`.
- One tender line is a service rule. The schema does not enforce it.
- There is no idempotency key on `complete`. A retry while the return is `PENDING_AUTHORIZATION` calls the route again.
- Unresolved reservations do not expire. A `PENDING_MANAGER` return keeps its quantity until a manager approves or denies it. A `PENDING_AUTHORIZATION` return keeps its reservation until retry, denial, quantity failure, or recovery.
- The agent has no replay window. Protection is the shared secret plus the POS version check.
- Any authenticated employee can read any sale and any return.

## Policy

- Ceilings, behaviour weights, and restriction triggers are simulator settings. Changing a weight without changing `possim.behaviour.policy-version` is possible. Startup does not reject it.
- Behaviour `shadow` does not hold on the score. The score is written after settlement and can include the return that just completed.
- The agent policy `returna-policy-v1` can deny at a score of 80. The POS behavioural policy never denies on points. The two policies are both present. Only the agent policy runs when the route is `returna`, and only as a proposal.
- The agent's cashier-day count uses the JVM default zone and the return's open time. POS velocity uses `possim.exposure.zone` and the authorization evidence time. The `demo` profile sets the exposure zone to `UTC` and does not change the agent.
- A manager approval of one return does not clear a restriction and does not raise a ceiling.
- Repeated manager grants have no renewal cap and no fraud weight.
- Anonymous sales are not pooled. A missing customer adds `TX_NO_CUSTOMER` on the transaction only.

## Documentation discrepancies

These files disagree with the code. The code wins. They are kept as history or domain reference, with a status line at the top.

| Document | Disagreement |
| --- | --- |
| [Fraud risk engine design](fraud-risk-engine.md) | Sections 2–12 specify `returna-policy-v2`, family caps, and scope states (`MANAGER_APPROVAL_REQUIRED`, `UNDER_REVIEW`, `AUTHORIZED_TO_RESUME`) that are not the implementation. The implemented behaviour policy is `returna-behaviour-v1.1`. Restrictions are `operational_restrictions` with states `ACTIVE` and `AUTHORIZED`. |
| Same file, scenario S9 | Says a manager may approve a return they opened. `ManagerReviewService` rejects that approval. |
| Same file, scenario S7 | Says a `PENDING_MANAGER` return does not hold quantity. Reserved quantity is included in the remaining-quantity check. |
| Same file, "cannot detect" table | Says `CANCELLED` is unused. Recovery assigns it. |
| Same file, section 1 security row | Lists public receipt lookup as unhandled. Sale lookup requires an employee. |
| `ExposureService` class comment | Says there is no cancel and that a `PENDING_AUTHORIZATION` claim lasts until retry, quantity failure, or denial. Recovery also releases that claim. |
| [Frontend event tables](api/frontend-event-schema.md) | The client field `sequence` is stored as `event_sequence`. The tables are created. A stored row is client-reported evidence, not an activity event. |

## What is not claimed

The simulation matrices are not a production fraud rate. A hold is not a confirmed fraud event. A manager approval is not a legitimacy label. Nothing in this repository is a measured loss rate, a payment certification, or a production deployment guide.
