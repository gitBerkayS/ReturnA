# Manager review

A route decision of `MANAGER_REVIEW`, or an `APPROVE` that the POS tightens for stop-loss, stores return `status` `PENDING_MANAGER`. That is a hold, not a denial. The return's exposure reservation stays `RESERVED`, so the refund amount and the sale-line quantity stay claimed until a manager decides.

Only `MANAGER` can list held returns or record a decision. A `CASHIER` receives `403` with message `Forbidden`. The security rule rejects the cashier before the service runs. Any authenticated employee can still `GET /api/v1/returns/{returnId}` for a held return.

A manager `APPROVE` settles that one refund: `status` becomes `COMPLETED`, the reservation becomes `SETTLED`, the tender amount is set to the recalculated total, and the quantity is consumed. The approved amount then counts as settled exposure. The approval does not change the configured ceilings, does not remove `enforcement` or `assessment`, and does not authorize a later return. A manager `DENY` stores `DENIED`, sets the reservation to `RELEASED`, and does not consume quantity. Neither decision rewrites `assessment.decision`. That field stays the route decision.

## `GET /api/v1/returns`

Lists returns with `status` `PENDING_MANAGER`, sorted by `returnId` ascending.

Access: `MANAGER`. CSRF not required. Success: `200` and an array of [return objects](returns.md#return-object). Each object includes `assessment` when one was stored.

| Query | Type | Required | Rule |
| --- | --- | --- | --- |
| `status` | string | yes | Must be exactly `PENDING_MANAGER`. |

Any other value, or a missing parameter, is `400`: `Supported status filter is PENDING_MANAGER`. There is no filter for `COMPLETED`, `DENIED`, or `IN_PROGRESS`.

## `POST /api/v1/returns/{returnId}/manager-decisions`

Resolves one held return. The return must be `PENDING_MANAGER`, must not already have a manager decision, and must still be linked to its sale.

Access: `MANAGER`. CSRF required. Success: `200` and the return object. `managerReview` is set.

### Request

| Field | Type | Required | Rule |
| --- | --- | --- | --- |
| `decision` | string | yes | `APPROVE` or `DENY` after trimming. Case-sensitive. |
| `note` | string | no | Trimmed. Blank becomes `null`. Longer than 1000 characters is `400`. |

```json
{ "decision": "APPROVE", "note": "Customer is known" }
```

`APPROVE` requires at least one item, a selected tender, a positive refund total, and quantities that are still returnable. Those checks match [`complete`](returns.md#post-apiv1returnsreturnidcomplete). `DENY` does not recheck quantity.

### `managerReview`

| Field | Type | Description |
| --- | --- | --- |
| `employeeUsername` | string | Username of the manager who decided. |
| `decision` | string | `APPROVE` or `DENY`. |
| `note` | string or null | Trimmed note. |
| `decidedAt` | string | ISO-8601 instant. |

### Errors

| Status | When | Message |
| --- | --- | --- |
| `400` | `decision` is missing or blank | `Manager decision is required` |
| `400` | `decision` is anything else | `Manager decision must be APPROVE or DENY` |
| `400` | Note is longer than 1000 characters | `Manager note must be 1000 characters or fewer` |
| `400` | `APPROVE` and the quantity or total check fails | Same messages as return completion |
| `403` | Authenticated role is not `MANAGER` | `Forbidden` |
| `404` | The id is missing or is not a return | `Return {returnId} was not found` |
| `409` | `status` is not `PENDING_MANAGER` | `Return is not waiting for a manager` |
| `409` | A decision is already stored | `This return already has a manager decision` |
| `409` | `APPROVE` and the return has no items or no tender | `Return has no items` or `Select a refund tender before completing the return` |
| `409` | The return is not linked to a sale | `Return is not linked to an original sale` |

A second decision is `409` even when the first decision denied the return. `complete` on a `PENDING_MANAGER` return is also `409`. The manager decision is the only implemented way to leave the hold.
