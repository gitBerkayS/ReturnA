# POS capability gaps

The sections below are required by the cashier sequence and by [Fraud cases](../fraud-cases.md). Customer search, purchase history, associating an existing customer with a receipt-backed return, and blind returns for an existing customer are implemented. The remaining sections are not implemented. Their `501` routes stay `501`. POS event ingestion records a claim and does not perform any of them.

## Customer search

Implemented. `GET /api/v1/customers?query=` returns a page of customer ids, names, emails, and phones. The contract is [Customers](customers.md#get-apiv1customers).

The query is required, each page holds at most 50 customers, and the raw query is not written to an activity row or a POS event. Search does not create a customer, attach one, or change a restriction. Any authenticated employee may search.

Fraud cases: [Searching for someone else's purchase](../fraud-cases.md#searching-for-someone-elses-purchase). The signal is still repeated searches, profile views, and a later attachment or mismatch. This route does not record the search string, so that signal is not produced here. A client may still send `customer_search_submitted` through [POS events](pos-events.md). That row stores field names and a result count, not the text.

## Customer purchase history

Implemented. `GET /api/v1/customers/{customerId}/purchases` lists completed sale lines and the refundable quantity. `/transactions` lists the customer's sales and returns. `/activity` lists server activity and client events linked to those transactions. The contract is [Customers](customers.md).

The employee who can open a return can read the history. The response does not reserve quantity and does not authorize a refund. Remaining quantity and the price paid come from the sale lines and from the same return-quantity calculation the refund engine uses. The client does not supply either.

`POST /api/v1/customers` and `PATCH /api/v1/customers/{customerId}` are still `501`.

Fraud cases: [Refund of an item not in purchase history](../fraud-cases.md#refund-of-an-item-not-in-purchase-history), [Declined purchase-history check followed by a no-receipt return](../fraud-cases.md#declined-purchase-history-check-followed-by-a-no-receipt-return), [Same purchase refunded more than once](../fraud-cases.md#same-purchase-refunded-more-than-once), and [Wardrobing](../fraud-cases.md#wardrobing). Wardrobing still needs an inspection result. History alone does not decide it. A purchase-history miss does not open a return.

## Customer-associated returns

Implemented for an existing customer on a receipt-backed return. `POST /api/v1/returns` still copies the purchaser from the completed sale and does not accept a customer id. `PATCH /api/v1/returns/{returnId}` sets, replaces, or clears `returningCustomerId`. The contract is [Returns](returns.md#patch-apiv1returnsreturnid). `POST /api/v1/customers` stays `501`, so a cashier cannot create a customer.

The signed-in employee is the actor. A `customer_attached` event can be stored beside the change and does not perform it. A reported `operatorId` is not the actor. The change is accepted only in `IN_PROGRESS` and `READY_FOR_TENDER`, and only while this return has no `RESERVED` exposure row. A held, denied, completed, or cancelled return stays unchanged.

The sale, the purchaser copy, quantities, unit prices, and the refund total stay as they were. Exposure and behavioural history stay on the purchaser. A restriction on the purchaser, the current returning customer, the proposed customer, or the cashier blocks the change while enforcement is on. Removing the association does not clear that block.

Fraud cases: [One receipt used with different customers](../fraud-cases.md#one-receipt-used-with-different-customers), [No-receipt refunds on newly created customers](../fraud-cases.md#no-receipt-refunds-on-newly-created-customers), and [No-receipt returns of the same item at different stores](../fraud-cases.md#no-receipt-returns-of-the-same-item-at-different-stores). Naming a different returning customer does not add a score. A no-receipt return is a [blind return](#blind-returns).

## Blind returns

Implemented for an existing customer. `POST /api/v1/returns` with `returnBasis` `BLIND`, `customerId`, `storeId`, and `registerId` opens the return. The contract is [Returns](returns.md#blind-return). Items are added by product `sku`. The server snapshots the catalogue `currentPrice` onto the line. Client prices are rejected. Refund tender is `STORE_CREDIT` only. Settlement always requires manager review (`BLIND_RETURN_REVIEW`) unless the authorization route denies. `POST /api/v1/customers` stays `501`, so anonymous and newly created customers are out of scope.

`proof_type_selected` and `blind_return` can be stored as evidence. They do not create the return. A manager claim inside an event is not the authorization. Existing restriction checks and grants still apply. Creating the return does not settle it. Blind returns appear on the customer's transactions and activity. They do not appear as purchases.

Fraud cases: [Blind return after failed receipt lookups](../fraud-cases.md#blind-return-after-failed-receipt-lookups), [Blind return after a fully returned receipt](../fraud-cases.md#blind-return-after-a-fully-returned-receipt), [Declined purchase-history check followed by a no-receipt return](../fraud-cases.md#declined-purchase-history-check-followed-by-a-no-receipt-return), [No-receipt credit applied to a new sale](../fraud-cases.md#no-receipt-credit-applied-to-a-new-sale), [No-receipt refunds on newly created customers](../fraud-cases.md#no-receipt-refunds-on-newly-created-customers), and [No-receipt returns of the same item at different stores](../fraud-cases.md#no-receipt-returns-of-the-same-item-at-different-stores).

## Price overrides

Required data: a return line's unit price is the original sale line's `actualUnitPrice`. The create request rejects a client price and a client refund total. `GET .../price-limits` returns `501`. There is no price-modification record.

API: an override is a server operation on a return line, with the new unit price computed or checked on the server. `price_override_applied` can record that the register asked. It does not change the line. A later `complete` still settles the sale price.

Authorization: the employee who changes the price is the session employee. If the change requires a manager, that manager is a separate signed-in decision, not `approvingUserId` on the event. A cashier cannot approve their own return.

Financial integrity: the refund total is recalculated by `RefundCalculator` from the stored line price. An override must not raise an exposure ceiling, clear a restriction, or settle the return. The client does not send the refund total.

Fraud cases: [Refund price raised by an override](../fraud-cases.md#refund-price-raised-by-an-override), [Refund above the price paid](../fraud-cases.md#refund-above-the-price-paid), and [Repeated markdowns by the same cashier and approver](../fraud-cases.md#repeated-markdowns-by-the-same-cashier-and-approver).

## Manual discounts

Required data: there is no discount entity. Promotional deal prices are outside the current refund path. `manual_discount_applied` is stored as evidence and does not change a price.

API: a discount is a server-priced reduction on a sale or return line, with a reason code the server accepts. The event can sit beside that operation. The event amount is not the posted amount.

Authorization: same rule as a price override. A manager requirement is a separate signed-in decision.

Financial integrity: the server calculates the discount and the resulting price. A client amount is not posted. The reduction is capped by the server rule. It does not consume a reservation by itself and does not settle tender.

Fraud cases: [Repeated markdowns by the same cashier and approver](../fraud-cases.md#repeated-markdowns-by-the-same-cashier-and-approver) and [Manually keyed sale with a large reduction](../fraud-cases.md#manually-keyed-sale-with-a-large-reduction). The deal-engine promotion case is not a manual discount.

## Manager-authorized price changes

Required data: manager authorization today covers restriction grants and held-return `APPROVE` or `DENY`. It does not cover a price. An event's `approvingUserId` is a reported string. It does not create a `ManagerReview` and it does not change a line.

API: a price change that needs a manager is a manager route on that line or return, after the cashier has proposed the change. The decision record stores the signed-in manager. The cashier's event is not the decision.

Authorization: the caller is role `MANAGER`. A manager cannot approve a price change on a return they opened, matching the existing own-return rule. The decision does not authorize a different restricted operation and does not clear an active restriction.

Financial integrity: approval records the server-checked price. It does not raise a ceiling, release a reservation, or mark the return `COMPLETED`. Settlement remains `complete`.

Fraud cases: [Refund price raised by an override](../fraud-cases.md#refund-price-raised-by-an-override) and [Repeated markdowns by the same cashier and approver](../fraud-cases.md#repeated-markdowns-by-the-same-cashier-and-approver).
