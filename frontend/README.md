# ReturnA POS

A browser-based point-of-sale register for demonstrating return fraud checks. It looks and behaves like an Oracle Xstore-style register, and can run on its own (Demo mode) or against the **PosSim** backend (Connected mode), where every return is created, priced, scored and settled by PosSim.

The register is plain HTML and JavaScript with no build step. A small Node server serves the page and forwards API calls to PosSim.

This folder lives in the same Git repository as PosSim (repository root). Backend code stays at the repo root; the register stays under `frontend/`.

## Two modes

Switch with the **Mode** menu at the top of the page, or with `?mode=demo` / `?mode=connected` in the URL.

| | Demo | Connected to PosSim |
| --- | --- | --- |
| Backend | Built-in sample data, no server needed | PosSim on port 8080 |
| Sign on | `100` / `demo1234` (manager: `200` / `demo1234`) | `cashier` / `dev-password` (manager: `manager` / `dev-password`) |
| Risk result | Set with the **Demo RETURNA answer** switch | Decided by PosSim when the return is completed |
| Features | Everything | Only what PosSim supports (see below) |

## Requirements

- **Node.js** (any recent version) for the register's server.
- **Java 21 or newer** for PosSim. Only needed in Connected mode.
- An internet connection for the page's fonts (it still works offline, with system fonts).

## Quick start: Demo mode

From the repository root:

```bash
./scripts/dev-frontend.sh
# or: node frontend/pos/dev-server.js
```

Open <http://localhost:5510/?mode=demo> and sign on with `100` / `demo1234`.

## Quick start: Connected mode with risk scoring

Run two or three terminals from the **repository root** and leave them open. Start them in this order.

### macOS / Linux

**1. Scoring server (optional, port 8081)**

```bash
RETURNA_SHAREDSECRET=demo-secret ./scripts/dev-agent.sh
```

**2. PosSim (port 8080)**

```bash
# Local approvals only:
./scripts/dev-backend.sh

# Or send returns to the agent (same secret as terminal 1):
POSSIM_TENDER_AUTHORIZATIONROUTE=returna POSSIM_RETURNA_SHAREDSECRET=demo-secret ./scripts/dev-backend.sh
```

**3. Register (port 5510)**

```bash
./scripts/dev-frontend.sh
```

### Windows (PowerShell)

**1. Scoring server**

```powershell
cd C:\path\to\this\repository
$env:JAVA_HOME='C:\Program Files\Java\jdk-25.0.2'; $env:RETURNA_SHAREDSECRET='demo-secret'; .\mvnw.cmd -f returna-agent\pom.xml spring-boot:run
```

**2. PosSim**

```powershell
cd C:\path\to\this\repository
$env:JAVA_HOME='C:\Program Files\Java\jdk-25.0.2'; $env:POSSIM_TENDER_AUTHORIZATIONROUTE='returna'; $env:POSSIM_RETURNA_SHAREDSECRET='demo-secret'; .\mvnw.cmd spring-boot:run
```

**3. Register**

```powershell
cd C:\path\to\this\repository
node frontend\pos\dev-server.js
```

### Then

Open <http://localhost:5510/?mode=connected>, press **Ctrl+F5** (Cmd+Shift+R on a Mac) once, and sign on as `cashier` / `dev-password`.

The secret can be any word, as long as the agent and PosSim use the same one. If PosSim is started without the `returna` settings (plain `./scripts/dev-backend.sh`), it still works but the `local` route decides settlement.

## Demo script

1. Sign on as `cashier` / `dev-password`, press **Return Item**.
2. **Approved return:** search for `Lovelace`, receipt **100003** (Winter Jacket), **Return All**, reason **Changed Mind**, condition **New**, tender **Cash**. It scores low and the refund is paid.
3. **Held for a manager:** search for `Lovelace`, receipt **100001** (Sony Headphones), reason **Wrong Item**, tender **Cash**. It scores medium, and the **Risk Review** screen shows the level, score and reasons.
4. Press **Manager Approval**, sign in as `manager` / `dev-password`, add an optional note, and press **Approve** (Enter) or **Deny** (F3).

### How PosSim scores a return (agent route)

| Rule | Points |
| --- | --- |
| Refund of $200 or more | 15 |
| Item in a high-risk category (Sony Headphones, Winter Jacket) | 10 |
| Reason: wrong item | 20 |
| Item or reason: damaged | 10 |
| Opened or used item returned within 7 days | 25 |
| Customer with 3 or more returns in 90 days | 25 |
| Same product returned before | 20 |
| Refund at least twice the customer's usual amount | 15 |
| No customer on the return | 10 |

| Score | Level | Result |
| --- | --- | --- |
| 0–39 | Low | Approved |
| 40–79 | Medium | Held for a manager |
| 80–100 | High | Denied |

The sample sales are 43 days old, so the 7-day rule never fires with the seed data. These values come from PosSim's documentation; PosSim is the source of truth.

### Sample data (PosSim dev profile)

| Customer | Receipt | Items |
| --- | --- | --- |
| Ada Lovelace (555-0100) | 100001 | Sony Headphones x1, $299.99 |
| Grace Hopper (555-0101) | 100002 | Running Shoes x2, $89.99; Water Bottle x3, $12.50 |
| Ada Lovelace | 100003 | Winter Jacket x2, $199.99 |

### Resetting between rehearsals

Every completed return is real in PosSim, so items show as "already returned" afterwards. Returns left on hold also keep their items reserved. To reset, stop PosSim, start it again, then press **Restart simulation** in the register and sign on again. PosSim's default profile keeps its data in memory and reloads the sample data on every start.

## What Connected mode changes

The register talks to PosSim (`/api/v1`) for every step of a return:

| Register step | PosSim call |
| --- | --- |
| Sign on | `POST /auth/login` |
| Customer search | `GET /customers?query=` (phone, else name, else customer number) |
| Customer selected | `GET /customers/{id}/purchases` |
| Receipt lookup | `GET /transactions?receiptNumber=` |
| First receipt line | `POST /returns` with the sale id, then `PATCH /returns/{id}` when a returning customer is attached, then `POST /returns/{id}/items` per line (never a price) |
| Blind return | Client support exists, but Connected mode keeps it switched off until the blind-return backend WIP is committed. Then: `POST /returns` with `returnBasis` `BLIND`, customer, store `104`, register `1`, and items by catalogue `sku` |
| Void line, change quantity | `DELETE` / `PATCH /returns/{id}/items/{itemId}` |
| Tender | `PUT /returns/{id}/tender`, then `POST /returns/{id}/complete` |
| Held for a manager | `POST /returns/{id}/manager-decisions` with the manager's own credentials. That request does not replace the cashier's session |
| Clear register (Esc) | Clears the register transaction only. Does not call `POST /returns/{id}/cancel` (`501`). Any open PosSim return stays in its current status |

PosSim decides the refund amount. A receipt return uses the price paid on the original sale. Return lines carry no tax, and there is no 30-day return window.

Remaining refundable quantities come from `GET /customers/{customerId}/purchases` using the sale's `customerId` (original purchaser), not the returning customer. The register does not invent remaining qty. PosSim has no product-list API; seed catalogue SKUs are documented for when blind returns are enabled.

**Features switched off in Connected mode** because PosSim does not support them (or the matching backend is still WIP). Their keys are greyed out and explain why; the code stays in place for Demo mode:

- Till operations: post void, paid out, no sale, safe drop, till reconcile
- Training mode
- Price override, change price and discounts on return lines
- Credit card and serial number receipt lookup
- Creating a customer
- Cancelling after the cash drawer opens
- Returns from more than one receipt in a transaction
- A return and a new sale in the same transaction
- Blind / no-receipt returns (until the blind-return backend lands)

### Events

The register records every action as a structured event (see [pos/RETURN-EVENT-CATALOG.md](pos/RETURN-EVENT-CATALOG.md)). In Connected mode, events in PosSim's 70-event catalog are also sent to `POST /api/v1/pos-events` in the background. PosSim stores them as an activity log only; they do not affect the risk decision, and nothing waits for them. Run `PossimEvents.status()` in the browser console to see what was sent or skipped.

## Files

| File | Purpose |
| --- | --- |
| `pos/Mock Returns.html` | The page: layout and styles |
| `pos/pos-app.js` | Register logic and screens |
| `pos/pos-config.js` | Demo / Connected mode and feature switches |
| `pos/pos-workflow.js` | Guide text shown beside the register |
| `pos/pos-demo-data.js` | Demo mode sample customers, sales and employees |
| `pos/pos-api.js` | Demo mode stand-in backend |
| `pos/pos-events.js` | Local event history |
| `pos/possim-api.js` | PosSim API client (session, CSRF, calls) |
| `pos/possim-events.js` | Converts events to PosSim's catalog and sends them |
| `pos/dev-server.js` | Serves `pos/` and forwards `/api/` to PosSim |
| `pos/RETURN-EVENT-CATALOG.md` | Event reference |

`dev-server.js` settings: `PORT` (default `5510`) and `POSSIM_URL` (default `http://localhost:8080`). It must be used for Connected mode: it keeps the page and the API on the same origin, so PosSim's session cookie and CSRF token work, and it stops the browser's own sign-in pop-up.

## Troubleshooting

| Problem | Fix |
| --- | --- |
| "PosSim is not reachable", or `502` errors in the console | PosSim is not running on port 8080. Start the backend. |
| "Port 8080 was already in use" when starting PosSim | Another PosSim is already running. Stop it, or use that one. |
| Changes do not show, or events are not sent | The browser cached old files. Press Ctrl+F5 (Cmd+Shift+R on a Mac). |
| Every return is approved | PosSim was started without the `returna` route settings, or the scoring agent is not running. |
| "Already returned or on hold" on a receipt | Reset PosSim (see above). |
| Signed out after a manager decision | The session employee changed. Sign on again as the cashier. A manager decision sent with that manager's password keeps the cashier session. |
