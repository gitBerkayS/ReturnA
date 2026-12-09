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

- [Frontend integration](docs/api/frontend-integration.md) — cashier sequence, holds, restrictions, grants, cycles, recovery, and error codes
- [POS events](docs/api/pos-events.md) — client-reported register events
- [API](docs/api/README.md) — route index
- [Authentication](docs/api/authentication.md) — session and CSRF
- [Errors](docs/api/errors.md) — HTTP bodies
- [Restrictions](docs/restrictions.md) — trigger rules and grant coverage
- [Architecture](docs/architecture.md) — authorization routes and the Returna agent
- [Configuration](docs/configuration.md) — properties, accounts, and seed data
- [Simulation](docs/simulation-evaluation.md) — synthetic policy comparison
- [Security review](docs/security-review.md) — deployment limits from the hardening pass

## Limitations

- Ceilings, behaviour weights, and restriction triggers are simulator settings. The [simulation](docs/simulation-evaluation.md) is not a measured fraud rate, and it is not a reason to turn enforcement on in the shipped file.
- `POST /api/v1/returns/evaluate`, customer routes, return patch, return cancel, and price-limit lookup answer `501`. Customer search, purchase history, blind returns, price overrides, and manual discounts are not implemented. The gap list is [POS capability gaps](docs/api/pos-capability-gaps.md).
- `POST /api/v1/pos-events` stores client-reported register events. Those events do not score risk and do not settle a refund.
- The status `APPROVED` is unused. `CANCELLED` is used only by manager recovery of `PENDING_AUTHORIZATION`.
- Cookies are not marked `Secure`. The H2 console is localhost-only and requires an employee session.
- There is no migration framework. `spring.jpa.hibernate.ddl-auto` is `update`.
