# Configuration

POS settings are in `src/main/resources/application.properties`. Agent settings are in `returna-agent/src/main/resources/application.properties`.

## POS

| Property | Default | Effect |
| --- | --- | --- |
| `spring.profiles.active` | `dev` | Loads [development seed data](#development-data). |
| `spring.datasource.url` | `jdbc:h2:mem:possim;DB_CLOSE_DELAY=-1` | In-memory database. Data lasts until the process exits. |
| `spring.datasource.username` | `sa` | H2 user. |
| `spring.datasource.password` | `possim` | H2 password. |
| `spring.h2.console.enabled` | `true` | Console at `/h2-console`. CSRF is ignored for `/h2-console/**`. |
| `spring.h2.console.path` | `/h2-console` | Console path. |
| `spring.jpa.hibernate.ddl-auto` | `update` | Schema is updated on startup. |
| `spring.web.error.include-message` | `always` | Authenticated error JSON includes `message`. See [Errors](api/errors.md). |
| `possim.tender.authorization-route` | `local` | `local` or `returna`. See [Architecture](architecture.md). |
| `possim.returna.base-url` | `http://localhost:8081` | Agent origin. A trailing slash is removed. |
| `possim.returna.read-timeout` | `2s` | Connect timeout and read timeout for the agent call. |
| `possim.returna.shared-secret` | empty | Required when the route is `returna`. Sent as `X-Returna-Token`. Empty is valid for the `local` route. Startup fails if the route is `returna` and this is blank. |
| `possim.durability.allow-ephemeral-enforcement` | `false` | When `false`, `behaviour.enforcement=enforce` or `restriction.enforcement=enforce` refuses to start on `jdbc:h2:mem`. The test profile sets it `true`. A pilot uses the durable profile instead. |
| `spring.h2.console.settings.web-allow-others` | `false` | Must stay `false`. Startup fails if it is `true`. The console is localhost-only and requires an employee session. |
| `possim.currency` | `CAD` | `currency` on return responses, exposure reservations, and the agent request. |
| `possim.exposure.policy-version` | `returna-exposure-v1` | Stamped on a reservation when it is claimed. Bump it when a ceiling changes. |
| `possim.exposure.customer-limit` | `1000.00` | Automatic customer ceiling for a rolling 24 hours. An equal total may settle. |
| `possim.exposure.employee-limit` | `2000.00` | Automatic employee ceiling for the calendar day. An equal total may settle. |
| `possim.exposure.zone` | empty | Zone for the employee exposure day. Empty uses the JVM default zone, which is also what the v1 cashier-day count uses. |
| `possim.behaviour.policy-version` | `returna-behaviour-v1.1` | Stamped on each behavioural evaluation. Bump it when a weight or threshold changes. |
| `possim.behaviour.enforcement` | `shadow` | `shadow` stores the behavioural score after settlement and does not change it. `enforce` scores the candidate inside the settlement transaction and can hold that return. Any other value prevents startup. |
| `possim.restriction.policy-version` | `returna-restriction-v1` | Stamped on a restriction when it is created. Bump it when the trigger rules change. |
| `possim.restriction.enforcement` | `off` | `off` stores nothing and blocks nothing. `enforce` records a qualifying customer or employee restriction and refuses later risk-bearing work on that scope. A behavioural restriction also requires `possim.behaviour.enforcement=enforce`. Stop-loss can still restrict while behaviour is `shadow`. Any other value prevents startup. See [Restrictions](restrictions.md). |
| `possim.restriction.authorization-ttl` | `PT30M` | How long one scope grant lasts. The server writes the timestamps. This does not change a score or a ceiling. |
| `possim.restriction.authorization-max-amount` | `2000.00` | The most one grant may allow. It is not added to either exposure ceiling. |
| `possim.blind-return.max-refund` | `200.00` | Maximum server-calculated refund total on one blind return. Equal amounts are allowed. |
| `possim.blind-return.max-line-quantity` | `2` | Maximum quantity on one blind line. |
| `possim.blind-return.max-lines` | `5` | Maximum number of lines on one blind return. |
| `possim.cors.allowed-origins` | empty | Exact browser origins that may call `/api/**` with credentials. Empty sends no CORS headers. A value containing `*` is rejected at startup. See [Authentication](api/authentication.md). |

Blind-return limits are eligibility rules for returns without a verified purchase. They are not behavioural weights and they are not exposure ceilings. The catalogue snapshot used for a blind line is the product's `currentPrice` at item selection. A product whose catalogue price is missing, zero, negative, or already above `max-refund` is rejected.

These ceilings are simulator defaults. They are not measured fraud thresholds. Exposure is independent of the behavioural score.

### Behaviour weights

`application.properties` sets `possim.behaviour.policy-version` and `possim.behaviour.enforcement` only. Point weights, caps, windows, and the band thresholds are field defaults on `BehaviourPolicy`. Spring binds `possim.behaviour.*` onto those fields when an operator sets them. Startup does not check that the policy version changed with the number. The defaults and the decision order are in [Risk and decision engine](risk-engine.md).

### Logging and recovery

There is no logging configuration in the repository. The process uses Spring Boot's default console logging. `BehaviourShadowService` logs a warning and discards the score when the post-commit shadow write fails. The settlement is already committed in that case. There is no request log and no separate audit file. Audit rows are `activity_events` in the same database. See [Persistence](persistence.md).

Troubleshooting starts with the HTTP body. Authenticated errors include `message`. The five operational codes (`ROUTE_FAILED`, `BEHAVIOUR_EVALUATION_FAILED`, `FINANCIAL_EVALUATION_FAILED`, `DECISION_PERSISTENCE_FAILED`, `RESTRICTION_PERSISTENCE_FAILED`) are in [Security](security.md). A return left in `PENDING_AUTHORIZATION` is recovered by a manager, not by restarting the process. The call is [Workflows](workflows.md#authorization-recovery). Restarting the default in-memory database drops the return.

The H2 console is at `http://localhost:8080/h2-console` after an employee login. JDBC URL, user, and password are the datasource properties above. Do not set `spring.h2.console.settings.web-allow-others`.

Deployment that must keep rows uses the `durable` profile, or `demo` when the enforcement switches must be on. Both are H2 files. There is no other database, no migration tool, and no TLS terminator in this repository. Cookies are not marked `Secure`. The limits are [Limitations](limitations.md).

### Durable database

The default datasource is in-memory H2. It does not keep reservations, restrictions, or settlements across a process restart. That is acceptable for the shipped shadow and off switches. Turning either enforcement switch on against `jdbc:h2:mem` prevents startup unless `possim.durability.allow-ephemeral-enforcement=true`. A file-backed profile is provided for a run that must keep those rows:

```bash
./mvnw spring-boot:run -Dspring-boot.run.arguments="--spring.profiles.active=dev,durable"
```

`application-durable.properties` points JDBC at `./data/possim`. The dev profile still loads the sample employees, products, and sales. `./data/` is local runtime state. This profile does not change behaviour or restriction enforcement.

### Demonstration profile

`application-demo.properties` is a separate file database and turns both enforcement switches on. It is not active unless the profile is selected, and it does not change `application.properties`.

```bash
./mvnw spring-boot:run -Dspring-boot.run.arguments="--spring.profiles.active=dev,demo"
```

| Setting | Demo value |
| --- | --- |
| Datasource | `jdbc:h2:file:./data/demo-possim` |
| `possim.behaviour.enforcement` | `enforce` |
| `possim.restriction.enforcement` | `enforce` |
| `possim.exposure.zone` | `UTC` |

`dev` still loads the sample employees, products, and sales. The file is not `./data/possim`, so a durable run and a demo run do not share rows. Delete `./data/demo-possim.*` before a later demo if the seed sales must be inserted again. Behaviour windows and the employee exposure day use `UTC` in this profile only. The Returna agent's cashier-day count still uses the JVM default zone, because that snapshot is built apart from `possim.exposure.zone`.

The authorization route stays `local` unless the command line also sets `returna`. Enforcement on this file is accepted by startup. The same flags on `jdbc:h2:mem` are refused.

The server port is Spring Boot's default, `8080`, unless `server.port` is set.

Start the POS on the Returna route. The secret is chosen for that run and is not a shipped credential:

```bash
./mvnw spring-boot:run -Dspring-boot.run.arguments="--possim.tender.authorization-route=returna --possim.returna.shared-secret=change-me"
```

The agent process uses the same value:

```bash
./mvnw -f returna-agent/pom.xml spring-boot:run -Dspring-boot.run.arguments="--returna.shared-secret=change-me"
```

## Returna agent

| Property | Default | Effect |
| --- | --- | --- |
| `server.port` | `8081` | Agent listen port. |
| `returna.shared-secret` | empty | Required. The process does not start while this is blank. It must equal `possim.returna.shared-secret`. |
| `returna.policy.cashier-returns-today` | `5` | `CASHIER_VELOCITY` fires when `history.cashierCompletedReturnsToday` reaches this value. |

The agent does not set `spring.web.error.include-message`. Its `400` body omits `message`.

## Development data

`DemoTransactionLoader` runs only in the `dev` profile. It upserts by natural key:

| Record | Key | On startup |
| --- | --- | --- |
| Employee | username | Password hash and role are updated. |
| Customer | email | Inserted if the email is absent. |
| Product | SKU | Description, current price, and risk category are updated. |
| Sale | receipt + store + register + business date | Inserted only when that key is absent. |

Restarting the process loads an empty H2 database, so the sales are inserted again. A second insert in the same process does not duplicate a sale.

### Accounts

| Username | Password | Role |
| --- | --- | --- |
| `cashier` | `dev-password` | `CASHIER` |
| `manager` | `dev-password` | `MANAGER` |

The password is encoded with BCrypt on each startup. These accounts are not created when the `dev` profile is off.

### Customers and products

| Customer | Email | Phone |
| --- | --- | --- |
| Ada Lovelace | `ada@example.com` | `555-0100` |
| Grace Hopper | `grace@example.com` | `555-0101` |

| SKU | Description | Current price | `returnRiskCategory` |
| --- | --- | --- | --- |
| `SONY-001` | Sony Headphones | `349.99` | `HIGH` |
| `NIKE-002` | Running Shoes | `89.99` | `NORMAL` |
| `BOTTLE-003` | Water Bottle | `12.50` | `NORMAL` |
| `JACKET-004` | Winter Jacket | `349.99` | `HIGH` |

Current price is not the price paid, and it is not a field on the [sale response](api/transactions.md#sale-object). The agent request sends it as `currentPrice`, half-up to two decimal places. `HIGH` adds the `HIGH_RISK_CATEGORY` reason.

### Sales

All three are `COMPLETED` sales at store `001`, register `02`, business date `2026-10-27`, occurred at `2026-10-27T12:00:00Z`, recorded by `cashier`.

| Receipt | Customer | Tender on the sale | Lines, quantity at the price paid |
| --- | --- | --- | --- |
| `100001` | Ada Lovelace | `CASH` | `SONY-001`, 1 at `299.99` |
| `100002` | Grace Hopper | `ORIGINAL_CARD` | `NIKE-002`, 2 at `89.99`; `BOTTLE-003`, 3 at `12.50` |
| `100003` | Ada Lovelace | `STORE_CREDIT` | `JACKET-004`, 2 at `199.99` |

The sale tender is the tender used at purchase. It does not select the refund tender. Refund lookup returns `actualUnitPrice` at scale 4 (`299.9900`). Database ids are assigned on insert; receipt numbers are the stable keys.
