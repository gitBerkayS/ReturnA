# PosSim

PosSim is a retail POS backend used by the Returna project. It records completed sales and runs verified returns through a configurable tender-authorization route.

## Requirements

Java 21. Use the Maven wrapper (`./mvnw`) from the repository root.

## Run

```bash
./mvnw spring-boot:run
```

The `dev` profile is active by default. The database is in-memory H2, and the POS listens on port 8080. Sample employees, products, and sales are loaded on startup. That database does not keep refunds after the process exits. Use the `durable` profile when exposure has to survive a restart. See [Configuration](docs/configuration.md).

```bash
./mvnw test
```

The Returna agent is a separate process. Start it and select the `returna` route when refund authorization should be delegated. See [Architecture](docs/architecture.md).

## Documentation

- [API](docs/api/README.md) — cashier and manager HTTP contract
- [Frontend events](docs/api/frontend-events.md) — POS event catalog. [Tables](docs/api/frontend-event-schema.md)
- [Architecture](docs/architecture.md) — authorization routes and the Returna agent
- [Configuration](docs/configuration.md) — properties, development accounts, and seed data
