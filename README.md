# PosSim

PosSim is the retail POS backend for RETURNA. It records completed sales and runs verified returns through a tender-authorization route, exposure ceilings, an optional behavioural score, and optional persistent restrictions.

Shipped defaults do not enforce behaviour or restrictions. Behaviour is `shadow`. Restrictions are `off`. The database is in-memory H2. The authorization route is `local`.

## Requirements

Java 21. Use the Maven wrapper (`./mvnw`) from the repository root.

## Run

```bash
./mvnw spring-boot:run
```

The `dev` profile is active by default. The POS listens on port 8080 and loads sample employees, products, and sales. That database does not keep refunds after the process exits.

```bash
./mvnw test
```

The suite is the regression check for refund math, exposure, behaviour, restrictions, authorization, and the synthetic policy study.

## Demonstration

An isolated file database with behaviour and restriction enforcement turned on, without changing the shipped defaults:

```bash
./mvnw spring-boot:run -Dspring-boot.run.arguments="--spring.profiles.active=dev,demo"
```

The file is `./data/demo-possim`, separate from the durable profile's `./data/possim`. Accounts and seed sales are in [Configuration](docs/configuration.md). Delete `./data/demo-possim.*` to load the seed into an empty file again.

Use the `durable` profile when rows must survive a restart and enforcement stays at the shipped defaults. Use the `returna` route only with a shared secret that is not stored in the repository. Both are in [Configuration](docs/configuration.md).

## Documentation

The map of what is current, what is historical, and what is domain reference is [docs/README.md](docs/README.md).

Start here:

- [Configuration](docs/configuration.md) — properties, profiles, accounts, seed data, logging
- [Architecture](docs/architecture.md) — components, the authorization route, and the Returna agent
- [Risk and decision engine](docs/risk-engine.md) — behaviour policy, exposure ceilings, and decision order
- [Workflows](docs/workflows.md) — return, review, restriction, and recovery sequences
- [Persistence](docs/persistence.md) — schema, locks, and what survives a restart
- [API](docs/api/README.md) — routes, including stubs that return `501`
- [Frontend integration](docs/api/frontend-integration.md) — cashier sequence and error contract
- [Restrictions](docs/restrictions.md) — trigger rules and grant coverage
- [Security](docs/security.md) — sessions, the agent token, and current limits
- [Testing](docs/testing.md) — what the suite verifies
- [Limitations](docs/limitations.md) — gaps that are not implemented behaviour

The [simulation](docs/simulation-evaluation.md) is a synthetic study, not a measured fraud rate. The [fraud-risk design](docs/fraud-risk-engine.md) is not the running engine.

## Limitations

- Ceilings, behaviour weights, and restriction triggers are simulator settings. The simulation is not a reason to turn enforcement on in the shipped file.
- Customer search and purchase history are reads. `PATCH /api/v1/returns/{returnId}` associates an existing returning customer. `POST` and `PATCH` customer routes, `POST /api/v1/returns/evaluate`, return cancel, price-limit lookup, and `GET /api/v1/health` answer `501`. Blind returns, price overrides, and manual discounts are not implemented. The gap list is [POS capability gaps](docs/api/pos-capability-gaps.md).
- `POST /api/v1/pos-events` stores client-reported register events. Those events do not score risk and do not settle a refund.
- The status `APPROVED` is unused. `CANCELLED` is used only by manager recovery of `PENDING_AUTHORIZATION`.
- Cookies are not marked `Secure`. The H2 console is localhost-only and requires an employee session.
- There is no migration framework. `spring.jpa.hibernate.ddl-auto` is `update`. The database is in-memory H2 unless `durable` or `demo` is selected.

The full list is [Limitations](docs/limitations.md).
