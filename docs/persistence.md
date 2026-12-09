# Persistence

PosSim stores its own data through Spring Data JPA. Hibernate creates and updates tables on startup (`spring.jpa.hibernate.ddl-auto=update`). There is no migration tool and no second database. The Returna agent has no database.

`spring.jpa.open-in-view` is false. A request does not hold a persistence context open for the whole HTTP call. `complete` uses two transactions with the route call between them. Other mutating services use one transaction.

## Schema verification

The compiling mappings below were checked against H2 2.4.240 `INFORMATION_SCHEMA`. The check started the application against a temporary file, `jdbc:h2:file:/tmp/possim-schema-check`, with the shipped user and Hibernate settings, then stopped it and read the file. That file is not `./data/possim`. H2 stores unquoted identifiers in uppercase. The names in this document are the JPA names; unquoted SQL matches them.

| JPA mapping | Type H2 reported |
| --- | --- |
| `Long` identity | `BIGINT` |
| `BigDecimal`, precision 19, scale 2 or 4 | `NUMERIC(19, 2)` or `NUMERIC(19, 4)` |
| `Instant` | `TIMESTAMP WITH TIME ZONE` |
| `LocalDate` | `DATE` |
| `boolean` | `BOOLEAN` |
| `String` | `CHARACTER VARYING` of the mapped length |
| `@Enumerated(EnumType.STRING)` | `ENUM`. The `length` on that annotation is not a varchar length in this H2 database. |

There is no PostgreSQL driver or dialect in the project. None of these types were checked on PostgreSQL. The observed isolation was `READ_COMMITTED`. `application.properties` does not set it.

Named unique constraints and the indexes listed below are present. A column mapped with `unique = true` is enforced, and H2 assigns that constraint a generated name. That is how customer email and phone, employee username, product SKU, one manager review per return, and one route assessment per return are stored. Hibernate also adds an index for each foreign key, under a generated name.

`ON DELETE CASCADE` is set on three foreign keys: `refund_decisions.return_transaction_id`, `behavioural_evaluations.return_transaction_id`, and `behavioural_contributions.evaluation_id`. Every other foreign key is `NO ACTION`. Deleting lines or tenders through JPA is orphan removal, not a database cascade.

That start also created `pos_event`, `pos_event_named_field`, `pos_event_confirmed_item`, and `pos_event_related_transaction`. Those mappings are in the release. Named constraints are `uk_pos_event_id`, `uk_pos_named_field`, `uk_pos_confirmed_item`, and `uk_pos_related_tx`. Their foreign keys are `NO ACTION`. Child rows follow the parent through JPA cascade, not a database `ON DELETE CASCADE`.

## Environments

| Profile | JDBC URL | What survives process exit | Enforcement |
| --- | --- | --- | --- |
| Default (`dev` is active) | `jdbc:h2:mem:possim;DB_CLOSE_DELAY=-1` | Nothing. The next start loads an empty database and, because `dev` is on, inserts the seed again. | Shipped defaults: behaviour `shadow`, restrictions `off`. |
| `dev,durable` | `jdbc:h2:file:./data/possim` | Reservations, decisions, restrictions, and settlements | Still the shipped enforcement defaults. `dev` still seeds missing sales. |
| `dev,demo` | `jdbc:h2:file:./data/demo-possim` | Same, in a different file | Behaviour `enforce`, restrictions `enforce`, exposure zone `UTC` |
| `test` | Chosen by the test | In memory | `possim.durability.allow-ephemeral-enforcement=true` so a test may enforce on H2 memory. That file is not on the packaged classpath. |

`DeploymentGuard` refuses to start when behaviour or restrictions are `enforce`, the URL starts with `jdbc:h2:mem:`, and the ephemeral opt-in is false.

H2 file mode is not a production database. There is no PostgreSQL, Oracle, or other dialect in the project. `./data/` is local runtime state.

The intended production environment is not implemented. A deployment that must keep a hold across a restart needs a JDBC database that survives the process. The repository only provides H2 file profiles, `ddl-auto=update`, and no backup or migration procedure.

## Ownership

| Data | Owner | Who writes it |
| --- | --- | --- |
| Employees, customers, products, completed sales | POS | `DemoTransactionLoader` in the `dev` profile. No sale-entry API. |
| Returns, lines, tender | POS | Return services. The client does not send a price or a total. |
| Exposure reservation and stop-loss snapshot | POS | `ExposureService`, inside the caller's transaction |
| Refund decision | POS | `RefundDecisionService`, inside the apply transaction |
| Behavioural evaluation | POS | The apply transaction when behaviour is `enforce`. A later transaction when behaviour is `shadow`. |
| Route assessment | POS | `RiskAssessmentStore`, only when the route returned an assessment. The `local` route does not. |
| Manager review | POS | `ManagerReviewService`. One row per return. |
| Restriction and restriction events | POS | `RestrictionService`, only when restrictions are `enforce` |
| Activity events | POS | `ActivityEventRecorder`. Append-only from the API's point of view. |
| POS events | POS | `PosEventService`, one transaction per batch. Not a score, a price, or a settlement. |
| Agent score | Not stored by the agent | The POS copies it onto `risk_assessments` when the route is `returna` |

## Entity relationships

```mermaid
erDiagram
    employees ||--o{ retail_transactions : opens
    customers ||--o{ retail_transactions : "purchaser"
    customers ||--o{ retail_transactions : "returning customer"
    retail_transactions ||--o{ retail_transaction_lines : contains
    retail_transactions ||--o{ tender_lines : tenders
    products ||--o{ retail_transaction_lines : sells
    retail_transactions ||--o{ retail_transactions : "original sale"
    retail_transaction_lines ||--o{ retail_transaction_lines : "original line"
    retail_transactions ||--o| exposure_reservations : reserves
    retail_transactions ||--o| financial_enforcements : "stop-loss snapshot"
    retail_transactions ||--o| refund_decisions : decides
    retail_transactions ||--o{ behavioural_evaluations : scores
    behavioural_evaluations ||--o{ behavioural_contributions : explains
    retail_transactions ||--o| risk_assessments : "route assessment"
    risk_assessments ||--o{ risk_reasons : explains
    retail_transactions ||--o| manager_reviews : "one review"
    employees ||--o{ manager_reviews : decides
    retail_transactions ||--o{ activity_events : audits
    employees ||--o{ activity_events : acts
    operational_restrictions ||--o{ restriction_events : appends
    retail_transactions ||--o{ operational_restrictions : triggers
    refund_decisions ||--o{ operational_restrictions : explains
    employees ||--o{ operational_restrictions : authorizes
    employees ||--o{ pos_event : reports
    retail_transactions ||--o{ pos_event : "return or sale"
    pos_event ||--o{ pos_event_named_field : names
    pos_event ||--o{ pos_event_confirmed_item : items
    pos_event ||--o{ pos_event_related_transaction : related
```

Identity columns are `bigint` generated by the database. Optimistic `@Version` columns exist on `retail_transactions` and `exposure_reservations`. Restriction rows do not use `@Version`. A grant decision compares the `actionSequence` the client read.

## Tables

Names and constraints below are the JPA mappings. Hibernate may add foreign-key indexes of its own. Lengths are the declared column lengths.

### Identity and catalog

| Table | Keys and constraints |
| --- | --- |
| `employees` | PK `id`. Unique `username` (64). `password_hash` (255), `role` (32). |
| `customers` | PK `id`. Unique `email` (255), unique `phone` (32). `name` required. |
| `products` | PK `id`. Unique `sku` (64). `description` (512), `current_price` `decimal(19,4)`, `return_risk_category` (16). |

### Transactions

`retail_transactions` is both a sale and a return (`type` `SALE` or `RETURN`).

| Column | Notes |
| --- | --- |
| `id`, `version` | Identity and optimistic lock |
| `type`, `status` | Status values are `IN_PROGRESS`, `READY_FOR_TENDER`, `PENDING_AUTHORIZATION`, `PENDING_MANAGER`, `APPROVED`, `DENIED`, `COMPLETED`, `CANCELLED`. No service assigns `APPROVED`. |
| `receipt_number` | Nullable on a return. Sales use it. |
| `store_id`, `register_id`, `business_date`, `occurred_at` | Copied from the sale onto a return. `occurred_at` on a return is the instant the return was opened. |
| `settled_at` | Set when a refund settles. Null on a sale and on an unsettled return. Exposure does not invent one. |
| `employee_id` | Required. The employee who opened the return, not the manager who later decides it. |
| `customer_id` | Nullable. On a receipt return, the purchaser copied from the sale. On a blind return, the identified customer. The return API cannot change it. Exposure, behaviour, history, and the activity-event customer use this column. |
| `returning_customer_id` | Nullable FK to `customers`. On a receipt return, null until a cashier associates one and not an exposure subject. On a blind return, the same customer as `customer_id`. |
| `original_transaction_id` | The sale, for a receipt return. Null on a blind return. |
| `return_basis` | Nullable enum `RECEIPT` or `BLIND`. Null on an older row means receipt. |
| `purchase_verification` | Nullable enum `VERIFIED` or `UNAVAILABLE`. Null on an older receipt row means verified. |

Unique constraint `uk_receipt_store_register_date` on (`receipt_number`, `store_id`, `register_id`, `business_date`). The dev loader uses that key so a second insert in the same process does not duplicate a sale. Returns leave `receipt_number` null.

`retail_transaction_lines`: PK `id`. FK `transaction_id`, `product_id`. Optional FK `original_sale_line_id`. `quantity` and `actual_unit_price` are `decimal(19,4)`. Optional `price_source` (`ORIGINAL_PURCHASE` or `CATALOGUE_REFERENCE`) records where that unit price came from. `reason` (255) and `condition` (64) are strings, not database enums.

`tender_lines`: PK `id`. FK `transaction_id`. `type` (32), `amount` `decimal(19,4)`. The service keeps one tender on a return. The schema does not enforce that.

Deleting a transaction cascades to its lines and tenders in JPA. The API does not delete a settled return.

### Money and decisions

| Table | Uniqueness | Role |
| --- | --- | --- |
| `exposure_reservations` | `uk_exposure_reservation_return` on `return_transaction_id`. `@Version`. | One claim. `state` is `RESERVED`, `SETTLED`, or `RELEASED`. Amount `decimal(19,2)`. Copies the ceiling values used when the claim was made. |
| `financial_enforcements` | `uk_financial_enforcement_return` | One stop-loss snapshot. Not deleted when a manager later settles the return. |
| `refund_decisions` | `uk_refund_decision_return`. `OnDelete CASCADE` from the return. | Outcome, governing reason, comma-separated reason codes, scores, exposure windows, and the policy versions used. |
| `behavioural_evaluations` | Indexes `idx_behaviour_return`, `idx_behaviour_customer_time`, `idx_behaviour_employee_time`. Not unique per return. `OnDelete CASCADE`. | One stored scoring. Enforce writes it before the status change commits. Shadow can write another after commit. |
| `behavioural_contributions` | FK `evaluation_id`, cascade delete with the evaluation | One occurrence: scope, anomaly, family, points before and after the cap, window |
| `risk_assessments` | Unique `return_transaction_id` | Route assessment. Replaced when a later authorization stores one. |
| `risk_reasons` | FK `assessment_id` | `code` (64), `points`, `detail` (512) |
| `manager_reviews` | Unique `return_transaction_id`. FK `manager_id`. | `decision` (16), optional `note` (1000), `decided_at` |

### Restrictions and activity

`operational_restrictions`: unique `uk_operational_restriction_scope` on (`scope_type`, `subject_id`). States `ACTIVE` and `AUTHORIZED`. First-cycle evidence columns are not updated. Mutable columns are the cycle, current reason, action sequence, and the live grant. Columns are listed in [Restrictions](restrictions.md#stored-row).

`restriction_events`: index `idx_restriction_event_restriction` on `restriction_id`. Append-only from the service. Required columns are `event_type` (H2 `ENUM`), `reason` (`varchar(64)`), `actor_employee_id`, `return_transaction_id`, and `created_at`. `refund_decision_id` and `evidence` (`varchar(4000)`) are optional. The evidence column is `evidence`, not `detail`.

`activity_events`:

| Constraint | Columns |
| --- | --- |
| `uk_activity_event_id` | `event_id` (36) |
| `uk_activity_dedup` | `dedup_key` (160). A second insert with the same key fails. |
| `idx_activity_employee_time` | `employee_id`, `occurred_at` |
| `idx_activity_return_employee_time` | `return_employee_id`, `occurred_at` |
| `idx_activity_customer_time` | `customer_id`, `occurred_at` |
| `idx_activity_return_time` | `return_transaction_id`, `occurred_at` |
| `idx_activity_sale_time` | `original_sale_id`, `occurred_at` |
| `idx_activity_type_time` | `event_type`, `occurred_at` |
| `idx_activity_outcome_time` | `outcome`, `occurred_at` |
| `idx_activity_return_type` | `return_transaction_id`, `event_type` |

`evidence` is at most 2000 characters. Types are the `ActivityEventType` enum: return edits, `RETURN_CUSTOMER_ASSOCIATED`, authorization, manager decision, restriction lifecycle, and `AUTHORIZATION_RECOVERED`. `RETURN_CUSTOMER_ASSOCIATED` records a real change of the returning customer and is not read by scoring. The other return-edit, tender, and decision rows are behavioural evidence. They are not the frontend event catalog.

`POST /api/v1/pos-events` writes `pos_event` and its children. The column layout is [Frontend event tables](api/frontend-event-schema.md). The client field `sequence` is column `event_sequence`. `evidence_source` is `CLIENT`. The response field `evidence` is `CLIENT_REPORTED`. Ingest does not take the settlement locks. `activity_events` is a separate log written by the return, review, restriction, and recovery services.

## Transactions and locks

Lock order for settlement, completion, customer association, manager decision, and authorization recovery, implemented in `FinancialLockOrder`:

1. Every relevant customer, in ascending id: the purchaser copied onto the return, the sale's customer, the returning customer, and a proposed returning customer. Nulls are skipped. An anonymous return with no returning customer skips this lock and is not gathered into one customer.
2. Employees involved, in ascending id. Settlement of a return locks the opener. When restrictions are enforced, or when the call is a customer association, the actor is included when that person is not the opener.
3. Original sale, `SELECT … FOR UPDATE` via `findLockedById`.
4. The return, then `EntityManager.refresh`, so the status check sees the committed row. If the purchaser copy or the returning customer is no longer the id from the unlocked read, the call stops before it reserves or decides.

The ids for the earlier locks come from an unlocked read. The return is locked last.

While restrictions are off, item edits lock the sale and then the return. They do not take the customer lock. Customer association always uses the full order. While restrictions are `enforce`, creation, item edits, tender changes, completion, and manager decisions use the full subject order before the sale.

A scope grant locks only that subject, customer before employee, and does not lock the return. It cannot settle a return.

`complete` is two transactions:

| Transaction | Holds | Commits |
| --- | --- | --- |
| Prepare | Financial locks, or the narrower item locks when restrictions are off | Reservation `RESERVED`, status `PENDING_AUTHORIZATION` when it was `READY_FOR_TENDER`, an authorization-attempted activity row |
| Route | No POS transaction | Nothing in the POS database |
| Apply | The locks again | Decision, optional behaviour row, optional restriction, reservation state, return status, activity row. A failure rolls this transaction back. The prepare commit remains. |

Shadow scoring runs after apply commits, in `PROPAGATION_REQUIRES_NEW`, and takes the locks again. It must not run while apply still holds them.

A quantity failure in apply releases the reservation, sets the return back to `READY_FOR_TENDER`, stores no decision, and returns 409. A version mismatch leaves the status as it is, which can remain `PENDING_AUTHORIZATION`, and returns 409.

Operational failures (`ROUTE_FAILED`, `BEHAVIOUR_EVALUATION_FAILED`, `FINANCIAL_EVALUATION_FAILED`, `DECISION_PERSISTENCE_FAILED`, `RESTRICTION_PERSISTENCE_FAILED`) roll back the transaction that hit them. After a failed apply the return is still `PENDING_AUTHORIZATION` and the reservation is still `RESERVED`. A later `complete` can retry. The failure is also written as activity from a separate record path. See [Security review](security-review.md) for the fixed messages. The standing description is [Security](security.md).

## Concurrency

- One return has one reservation, one refund decision, one manager review, and one route assessment.
- Two completes of the same return are serialized by the return lock. The version check drops a stale apply.
- Two completes of different returns share a lock only when they share a customer, an employee, or a sale.
- Remaining quantity counts the purchased quantity, minus this return's lines, minus lines on `COMPLETED` returns, minus lines on other returns whose reservation is `RESERVED`. Two open baskets can select the same line until one of them reserves or settles.
- The unique key on (`scope_type`, `subject_id`) is the backstop for two decisions creating the same restriction. A unique violation rolls the decision back. It is not ignored.
- Activity `dedup_key` uniqueness stops a retried recovery or a retried grant event from inserting a second row. Recovery of an already `CANCELLED` return returns the current return and does not append another event.

## Guarantees and limits

- A settlement, its reservation change, its decision, and a restriction write in the apply transaction commit together or not at all.
- The route assessment is stored in that same apply path when the route returned one. A quantity failure does not store it.
- Shadow evaluation is not part of the settlement transaction. A crash after commit and before the shadow write loses the score and keeps the settlement.
- In-memory H2 drops every row on exit, including settled refunds.
- `ddl-auto=update` does not delete orphaned columns and does not version a schema. A mapping change on an existing file can fail at startup or leave old columns in place.
- `OnDelete CASCADE` from a return to its refund decision and behavioural evaluation, and from an evaluation to its contributions, is the only database cascade. A row deleted outside the API takes that history with it. Other foreign keys are `NO ACTION`.
