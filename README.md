# RETURNA / PosSim

Unified repository for the PosSim retail POS **backend** and the RETURNA register **frontend**. Each app keeps its own layout, dependencies, and runtime. Backend files stay at the repository root so Maven, Spring Boot, and existing docs keep working.

## Repository structure

```
.
├── src/                 # PosSim Spring Boot backend
├── returna-agent/       # Optional tender-authorization scoring agent
├── docs/                # Backend API and domain documentation
├── frontend/            # RETURNA register (HTML/JS + Node proxy)
│   └── pos/
├── scripts/             # Local start helpers
├── pom.xml
└── .env.example
```

Backend remains the primary Git repository. The frontend was imported under `frontend/` with its history preserved. Do not add nested Git repositories or submodules.

## Requirements

- **Java 21** and the Maven wrapper (`./mvnw`) for PosSim and the optional agent
- **Node.js** (any recent version) for the register’s development server — no `npm install`
- Optional shared secret when using the Returna agent route (never commit secrets)

## Environment configuration

See [`.env.example`](.env.example). Common values:

| Variable | Default | Used by |
| --- | --- | --- |
| `PORT` | `5510` | Frontend register |
| `POSSIM_URL` | `http://localhost:8080` | Frontend `/api/` proxy target |
| `POSSIM_TENDER_AUTHORIZATIONROUTE` | `local` (property default) | PosSim |
| `POSSIM_RETURNA_SHAREDSECRET` / `RETURNA_SHAREDSECRET` | empty | PosSim + agent when route is `returna` |
| `POSSIM_CORS_ALLOWEDORIGINS` | empty | PosSim only if a browser talks to `:8080` directly |

Connected mode does **not** need CORS: `frontend/pos/dev-server.js` serves the page and proxies `/api/` to PosSim so the session cookie and CSRF token stay same-origin. Prefer that over opening the HTML file directly or pointing the browser at `:8080`.

## Start both applications

Use two terminals from the repository root.

**1. Backend (port 8080)**

```bash
./scripts/dev-backend.sh
# or: ./mvnw spring-boot:run
```

**2. Frontend (port 5510)**

```bash
./scripts/dev-frontend.sh
# or: node frontend/pos/dev-server.js
```

Open [http://localhost:5510/?mode=connected](http://localhost:5510/?mode=connected). Sign on with `cashier` / `dev-password` (manager: `manager` / `dev-password`). Demo mode (`?mode=demo`) needs only the frontend.

### Optional: Returna scoring agent (port 8081)

```bash
RETURNA_SHAREDSECRET='your-local-secret' ./scripts/dev-agent.sh
```

Then start PosSim with the same secret and `POSSIM_TENDER_AUTHORIZATIONROUTE=returna`. Without the agent, the default `local` route still settles returns.

## Ports and API connectivity

| Process | Port | Role |
| --- | --- | --- |
| PosSim | `8080` | API at `/api/v1` |
| Register | `5510` | UI + `/api/` reverse proxy to PosSim |
| Returna agent | `8081` | Optional authorization route |

API contract: [docs/api/frontend-integration.md](docs/api/frontend-integration.md). Frontend client: `frontend/pos/possim-api.js`.

## Debugging together

1. Start PosSim, then the register. A `502` from the register means PosSim is not reachable at `POSSIM_URL`.
2. Use Connected mode and hard-refresh (`Ctrl+F5` / `Cmd+Shift+R`) after frontend changes.
3. Browser Network tab against `http://localhost:5510/api/v1/...` shows the proxied calls; PosSim logs show the backend.
4. Attach a Java debugger to the Spring Boot process; use browser DevTools for the register.
5. Restart PosSim to reset the default in-memory H2 seed after completed or held returns.

Seed accounts and sales: [docs/configuration.md](docs/configuration.md). Frontend details: [frontend/README.md](frontend/README.md).

## Backend-only commands

```bash
./mvnw spring-boot:run
./mvnw test
./mvnw spring-boot:run -Dspring-boot.run.arguments="--spring.profiles.active=dev,demo"
```

## Documentation

- [Configuration](docs/configuration.md) — properties, profiles, accounts, seed data
- [Architecture](docs/architecture.md) — components and the authorization route
- [API](docs/api/README.md) — routes and stubs
- [Frontend integration](docs/api/frontend-integration.md) — cashier sequence and errors
- [Limitations](docs/limitations.md) — known gaps
