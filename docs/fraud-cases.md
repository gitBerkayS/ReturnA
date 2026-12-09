# Return fraud cases

**Status: domain reference.** These patterns are review conditions. They are not the detection rules in the running POS. The backend can store the register catalog, and the decision engine does not read those rows. The implemented indicators are in [Risk and decision engine](risk-engine.md). Cases that are not implemented stay in this file on purpose.

Reference for the return-fraud patterns RETURNA is meant to recognize and evaluate. A matching pattern is a reason to inspect the evidence. It does not establish fraudulent intent, and it does not decide whether a refund should be paid.

An attempted refund and a settled refund are separate facts. A later correction, cancellation, or reversal changes what was actually paid. Compare amounts in one currency at a time. The examples below were written as decimal currency amounts. On a transaction that mixes a return with a sale, the net amount paid or refunded can hide the size of the return credit. The return-line value is the quantity times the unit refund price.

A **blind return** is a return processed without a matched original sale. The register records that the unverified path was used. That record does not show whether the customer had no receipt, whether the goods came back, or whether the refund was paid.

Counts, amounts, and time windows are the review conditions already defined for these patterns. They mark when activity is concentrated enough to examine. They are not measured fraud rates. A named time window includes both endpoints. A missing identifier, a gap that could hide a correction, or two conflicting records for the same event leaves that conclusion unsettled. If the register or the operator cannot be identified, keep the conclusion inside the stream that can be identified. Activity on two registers can be compared when both registers are present and the identifiers mean the same thing. A short transaction number is not enough to tie them together. A button press, a demo PIN, or a simulated drawer opening shows only the action that was recorded. Raw card numbers, PINs, barcodes, search text, and comment text are not evidence in these cases.

If the same item is on more than one line and the records cannot show which line changed, the observation stays unresolved. A second tender attempt is another attempt on the same return: use the proof, customer, lines, quantity, price, and tender active on that attempt. When the register clock and the server clock disagree, check both.

## No-receipt returns

### Blind return after failed receipt lookups

**Description.** Someone searches for an original sale, the search does not find one, and the return then continues as a blind refund. Repeated misses followed by a blind refund are the pattern. A single miss is weaker.

**Scenarios.**

- Several lookups in the same return finish with no matching sale. The cashier then selects a blind return, adds a line on that path, and starts tender for a refund of at least 100.
- The line is later tied to a verified receipt. That clears the blind-path condition for the line.

**Relevant events.** Unmatched `sale_lookup_completed` results during the return, then `proof_type_selected` with a blind return, a blind `return_line_added`, and `tender_started`. The refund amount at tender is the attempted amount. A settled amount requires the posted refund.

**Risk indicators.** At least two lookups that finished with no match, followed by a blind line and a tender of at least 100. Count distinct completed lookups. A lookup rejected because the input was incomplete adds nothing to the miss count.

**Relevant data.** Lookup results, the proof selected, the return path on the line, and the attempted refund. The posted refund, if the attempt settled.

**Exceptions.** One unmatched lookup, or a tender under 100, stays short of this pattern. A verified receipt used for the line afterwards clears it. A customer without a receipt can still be refunded under a no-receipt policy after a search that finds no sale.

**Related cases.** Blind return after a fully returned receipt. Declined purchase-history check followed by a no-receipt return. Refund of an item not in purchase history.

### Refund of an item not in purchase history

**Description.** A customer is attached, the item is not in that customer's purchase history, and the return of that item is confirmed and tendered anyway.

**Scenarios.**

- History for the attached customer and item misses, and confirmation is required. The cashier confirms the item is not in history, adds the line, and starts tender. Review when that line alone is worth at least 100 (`quantity × unit refund price`). The rest of the basket does not make a small line qualify.
- The confirmation is declined. That is a different pattern, below.
- The customer is changed before confirmation. The miss has to belong to the customer who is still attached.
- A later history match for the item clears the miss.

**Relevant events.** `customer_attached`, `purchase_history_miss` with confirmation required, `not_in_history_return_confirmed` with confirmation, `return_line_added`, and `tender_started`.

**Risk indicators.** An explicit confirmation that the item is absent from the attached customer's history, then a tender of that line at a line value of at least 100.

**Relevant data.** Customer identity, item, confirmation result, line quantity and unit refund price, and whether a later match replaced the miss.

**Exceptions.** A line of 20 inside a basket of 150 does not meet the line-value condition. A declined confirmation, a later history match, or a customer change before confirmation takes the activity outside this pattern. A legitimate extra item, a household purchase on another profile, or a purchase the history file has not caught up with can produce the same miss.

**Related cases.** Declined purchase-history check followed by a no-receipt return. Blind return after failed receipt lookups.

### Blind return after a fully returned receipt

**Description.** A receipt is found, and every line on it has already been returned. In the same session the cashier leaves that receipt and tenders a blind return.

**Scenarios.**

- A lookup matches, the receipt is blocked because all lines were already returned, and the session then takes the blind path, adds a blind line, and starts tender for any positive refund.
- The blocked lookup is followed only by a cancellation. That is an early observation, not this pattern.

**Relevant events.** Matched `sale_lookup_completed`, `receipt_return_blocked` for that receipt with all lines already returned, then a blind `proof_type_selected`, a blind `return_line_added`, and `tender_started`.

**Risk indicators.** The switch from a fully exhausted receipt to a blind tender in the same session.

**Relevant data.** The receipt that was blocked, and the blind line that was tendered. The block itself carries no item id. The original item has to be read from the sale before anyone describes this as a second refund of the same unit.

**Exceptions.** Cancelling after the block does not complete the pattern. Until the sale record identifies the item, this is a blind return after an exhausted receipt, not a duplicate refund of a named unit. A customer who is told the receipt is used up may still have a genuine no-receipt return for something else.

**Related cases.** Same purchase refunded more than once. Blind return after failed receipt lookups. Return quantity above the remaining allowance.

### Declined purchase-history check followed by a no-receipt return

**Description.** Purchase history does not contain the item, the return of that item is explicitly declined, and the same item is then added on a blind return for the customer who is still attached.

**Scenarios.**

- A history miss requires confirmation, the confirmation is declined, and a later blind line for that same item and customer reaches tender. There is no later acceptance and no later history match.
- A decline for item A followed by a return of item B is a different item. It does not complete this pattern.
- A later valid confirmation for the item clears this pattern. That later confirmation can become evidence for a refund of an item not in purchase history.

**Relevant events.** `purchase_history_miss`, `not_in_history_return_confirmed` with confirmation declined, then a blind `return_line_added` for the same item and attached customer, and a positive `tender_started`.

**Risk indicators.** The decline and the blind tender refer to the same item and the same still-attached customer, with nothing in between that accepts the return or finds the purchase.

**Relevant data.** Customer, item, the declined confirmation, the blind line, and any later match or acceptance.

**Exceptions.** A workflow that records a decline and then continues on the blind path by design can reproduce the sequence. Check that before treating it as a behavioural pattern.

**Related cases.** Refund of an item not in purchase history. Blind return after failed receipt lookups.

### No-receipt refunds on newly created customers

**Description.** One operator, in a short period, creates new customer profiles from the return flow and completes blind refunds under those new profiles.

**Scenarios.**

- For each transaction, a customer is created from the return flow, that customer is attached, a blind line is added, and the transaction completes with a positive refund. The new customer and the blind line are still active at completion.
- The review pattern is three such transactions for one operator and store within two hours. Each uses a distinct newly created customer. The blind lines together are worth at least 150.

**Relevant events.** `customer_created` from the return flow, `customer_attached`, blind `proof_type_selected`, blind `return_line_added`, and `transaction_completed` with a positive refund.

**Risk indicators.** Several completed blind refunds, close together, each under a customer profile that was created in that return.

**Relevant data.** Operator, store, created customer ids, blind line values (`quantity × unit refund price`), and completion time. Three single-line refunds of 50 meet the value condition.

**Exceptions.** Three returns under one new profile do not meet the pattern. Two new profiles plus a previously enrolled customer do not. Store enrollment rules and who else was on shift can explain a burst of new profiles. The register records do not show whether those profiles are the same person.

**Related cases.** No-receipt returns of the same item at different stores. Refunds from different customers paid to one destination.

### No-receipt returns of the same item at different stores

**Description.** The same customer returns the same item on the blind path at more than one store in a short time.

**Scenarios.**

- A known customer is attached, a blind return of an item is completed with a positive refund, and the same organization-wide customer id and item appear in at least two stores within 24 hours. Only the qualifying blind lines count. Review when their combined value reaches 200.

**Relevant events.** `customer_attached`, blind proof selection, blind `return_line_added`, and `transaction_completed` with a positive refund, across stores.

**Risk indicators.** The same customer and item, blind, in distinct stores, inside a day, at a combined blind value of at least 200. Two stores at 100 each meet that value.

**Relevant data.** An organization-wide customer id, item, store, and blind line value. A receipt-backed line is not part of the blind total.

**Exceptions.** Two workstations in one store do not meet the pattern. Store-local customer ids do not establish one person across the chain. A chain-wide return policy and separate purchases of the same item can explain the visits. Which store the merchandise came from requires a record other than the blind return.

**Related cases.** No-receipt refunds on newly created customers. Same purchase refunded more than once. Refund without the merchandise.

### No-receipt credit applied to a new sale

**Description.** A blind return line is left on the transaction after return mode ends, a sale line is added, and the completed basket still contains the return. The return can offset the purchase.

**Scenarios.**

- A blind line is added, return mode ends with return lines still on the transaction, and a sale line is added on that same transaction. Completion still shows return lines, and the blind line is still there.
- The review pattern is three distinct baskets for the same store and operator on one business date, each keeping at least 25 in blind line value.

**Relevant events.** Blind `return_line_added`, `return_mode_exited` with return lines remaining, `sale_line_added` on the same transaction, and `transaction_completed` with a return line count above zero.

**Risk indicators.** Repeated mixed baskets in which a blind credit survives into a completed sale.

**Relevant data.** Operator, store, business date, the surviving blind line and its value, and the posted basket totals. The net tender is not the credit. If more than one return line could be the survivor and the records do not identify it, leave the basket unresolved.

**Exceptions.** A return line that was removed does not qualify. A confirmed receipt-backed exchange does not qualify. Exchange policy and the posted totals are what show whether a credit was actually applied.

**Related cases.** Blind return after failed receipt lookups. Card purchase refunded in cash.

## Receipt and purchase misuse

### Return quantity above the remaining allowance

**Description.** The quantity requested on a receipt is higher than the quantity that receipt can still return. The excess is then confirmed and tendered.

**Scenarios.**

- Quantity validation fails because the requested quantity is above the maximum still eligible. Later, for the same receipt and item, both the confirmed quantity and the active return-line quantity are above the last known eligible quantity, and tender starts. One item is enough.
- The cashier requests 2 when 1 remains, then confirms 1. That is a correction.
- The cashier confirms 2 and tenders 2 when 1 remains. That is an attempted over-refund. If the refund is then rejected, the settled amount is zero. Keep the attempt and the rejection.

**Relevant events.** `receipt_quantity_validation_failed` (receipt, item, requested quantity, maximum eligible), then `receipt_return_quantities_confirmed` and `return_line_added` for that receipt and item, then tender.

**Risk indicators.** The confirmed and tendered quantity both exceed the eligible quantity last recorded for that receipt and item.

**Relevant data.** Receipt, item, requested quantity, eligible quantity, confirmed quantity, and the quantity on the active line. Refresh eligibility before treating an older failure as still true.

**Exceptions.** Matching the eligible quantity after a failed request is ordinary correction. A rejection at settlement means nothing was paid for the excess.

**Related cases.** Same purchase refunded more than once. Blind return after a fully returned receipt.

### One receipt used with different customers

**Description.** One receipt is associated with more than one customer profile in the same return, and the refund is tendered while a mismatched customer is still attached.

**Scenarios.**

- A single mismatch between a receipt and the attached customer is an early observation. Record the receipt and the attached customer, then see which customer and which receipt were actually used at tender.
- The stronger pattern is two mismatches in one session for the same receipt and two different customers. A mismatch names receipt R and customer A. Later, customer B is attached, and a second mismatch names R and B. At tender, A and B are different people, B is still attached, and an active return line for a positive amount references R.

**Relevant events.** `receipt_customer_mismatch`, `customer_attached`, `return_line_added` referencing the receipt, and `tender_started`.

**Risk indicators.** The receipt is tendered under a customer who is not the customer named on the earlier mismatch, after a second mismatch for a different attached customer.

**Relevant data.** Both mismatch pairs, the customer still attached at tender, and the receipt on the active line.

**Exceptions.** Looking at two profiles and attaching only one does not complete the pattern. Switching to the purchaser on the receipt before tender clears it. A gift receipt, a corrected customer, or two profiles for the same household can explain a mismatch.

**Related cases.** Out-of-window return after a rejected exception. Searching for someone else's purchase.

### Out-of-window return after a rejected exception

**Description.** A receipt is older than the return window. An exception is requested and rejected, and the receipt is still used for a refund attempt with no later approval.

**Scenarios.**

- In the same session, an override is requested because the receipt age is past the window, the result is a rejection, and tender is attempted on that receipt. Review when the full sequence shows no approval in between.
- Within 30 minutes, at a different register in the same store, a new session looks up that same receipt, adds a line from it, and starts a positive tender. Review as an attempted exception when the observed sessions contain no later approval for that receipt.
- A rejected request followed by an approved retry is a completed exception, not a bypass.

**Relevant events.** `return_window_override_requested` (receipt, receipt age, window length), `return_window_override_result` for the same receipt, and a later lookup, return line, and tender that use the receipt. An override result recorded against a demo PIN shows that a demo check was recorded.

**Risk indicators.** A rejection, then a tender of that receipt, with no approval for the receipt in the sessions that were observed. The cross-register form uses the same receipt within 30 minutes. A different receipt does not join.

**Relevant data.** Receipt, window, decision, registers, times, and any later approval. Both registers have to be in the record before a cross-register retry can be seen. If coverage is incomplete, the approval history is unknown.

**Exceptions.** A supervisor handoff with an approval record explains a second register. A gift receipt or another verified exception can explain an out-of-window receipt. A demo PIN is not, by itself, a record of a live supervisor approval.

**Related cases.** One receipt used with different customers. Same purchase refunded more than once.

### Same purchase refunded more than once

**Description.** Settled returns of one original sale line add up to more units than that line can still return.

**Scenarios.**

- Two or more receipt-linked return lines, on different transactions, refer to the same receipt and item. Posted lines are joined on the original sale line. Review as soon as the settled quantities on distinct, unreversed refund lines exceed the eligible purchased quantity by any amount. Include every store and channel the sale ledger covers.
- Two units sold, then two separate one-unit settlements, stays within the purchase. A third one-unit settlement is one excess unit.
- Two open returns both claim the last unit. One completes and the other fails the remaining-quantity check. That is one settled unit. It becomes a duplicate refund only when posted records show more units refunded than sold.

**Relevant events.** Receipt-linked `return_line_added` on separate transactions, plus the posted refund lines and the original sale line.

**Risk indicators.** Settled, unreversed quantity for one original sale line is above the quantity that was eligible.

**Relevant data.** Authoritative original sale line id, eligible quantity, and each settled quantity and its reversal state. A blocked attempt, a replayed journal row, or a refund that was fully reversed adds no quantity.

**Exceptions.** Separate legitimate returns that stay inside the purchased quantity are ordinary. A second attempt that never settles adds none.

**Related cases.** Return quantity above the remaining allowance. Blind return after a fully returned receipt. Refund without the merchandise.

### Searching for someone else's purchase

**Description.** Receipt and customer records are searched in a way that may be leading up to a refund of someone else's purchase. The search itself is only a lead.

**Scenarios.**

- A customer search completes, or a profile or receipt is viewed. That establishes that a search or a view happened.
- The sequence that matters is a later attachment, a mismatch, a credited line, and a refund.

**Relevant events.** `customer_search_completed` (result count and which fields were used), `customer_profile_viewed`, and receipt lookup events. Search text is not retained as case evidence.

**Risk indicators.** None from the search alone. Follow the search only when it connects to an attached customer, a receipt mismatch, and a refund line.

**Relevant data.** Result count, the names of the fields used, the profile or receipt viewed, and any later attachment, mismatch, line, and refund.

**Exceptions.** Country changes, comment length, keyboard shortcuts, and export clicks carry no weight on their own. Looking up a customer or a receipt is ordinary register work until it connects to a refund.

**Related cases.** One receipt used with different customers. Refund of an item not in purchase history.

## Refund value and where the money goes

### Refund price raised by an override

**Description.** A price override increases the unit refund on a return line, and that higher price is still in effect when tender starts.

**Scenarios.**

- An override raises the unit price of the return item from a positive starting price. The return line uses that price, and tender starts. Review when both of these are true: the unit price is at least 25 percent higher, and the line refund is at least 20 higher. Compare the starting price with the effective price once, then multiply by the final quantity.
- Raising 40 to 50 on two units is an increase of 20 and meets both conditions. One unit at that pair of prices is an increase of 10 and misses the amount condition.
- The price is put back before tender. The increase is cleared.

**Relevant events.** `price_override_applied` on the item, `return_line_added` whose unit refund price reflects the override, and tender.

**Risk indicators.** A unit increase that is both proportionally large and material in amount, still present at tender.

**Relevant data.** Price before and after the override, final quantity, and the line refund. Where the original sale is available, compare the override with the price the customer paid and with any authorized adjustment.

**Exceptions.** Restoring the price before tender clears the pattern. An authorized price match or price guarantee can explain a higher refund. A non-positive price rejected by the register is a different event and is not an upward override.

**Related cases.** Refund above the price paid. Repeated markdowns by the same cashier and approver.

### Refund above the price paid

**Description.** Merchandise bought at a discounted price is refunded, for the same quantity, at a higher merchandise value. This can happen with no price-override event on the return.

**Scenarios.**

- A sale lookup matches and a receipt-linked return line is added. The original sale line and the posted refund line are compared after discounts are allocated, on the same tax basis, under the store's return policy. Review when the refunded merchandise value exceeds the eligible amount for that quantity by at least 10.
- Two units bought at 40 net and refunded at 45 each are 10 over. That meets the condition.

**Relevant events.** Matched `sale_lookup_completed` and a receipt-linked `return_line_added`, joined to the original sale line and the posted refund line.

**Risk indicators.** The posted refund for those units is above the eligible paid amount by at least 10, after discounts and on a consistent tax basis.

**Relevant data.** Original sale line, discounts allocated to it, eligible amount, refunded quantity, posted refund, and the store policy. The current shelf price, or another line with the same item number, is not the price that was paid.

**Exceptions.** An authorized price guarantee can explain a refund above the discounted price.

**Related cases.** Refund price raised by an override. Repeated markdowns by the same cashier and approver.

### Refund amount increases after tender

**Description.** On a return-only transaction, the refund at completion is higher than the refund on the last tender start, and the lines did not change in between.

**Scenarios.**

- The last `tender_started` and the `transaction_completed` on the same return-only transaction differ, and the completed refund is higher. Review when the increase is at least 20, the return line count is the same positive number on both, the sequence is complete, the two amounts mean the same thing, and no line change sits between them.
- Tender at 80 and completion at 100 is an increase of 20.
- Tender at 80, an edit, a new tender at 100, and completion at 100 follows the edited tender. The completion matches the last tender.

**Relevant events.** The last `tender_started` and `transaction_completed` on that transaction, plus any line change between them.

**Risk indicators.** The completed refund is at least 20 above the last tender amount, with the same return line count and no intervening line edit.

**Relevant data.** Both amounts, both line counts, the events between them, and the posted refund. Rounding and tax treatment can change an amount without a line edit.

**Exceptions.** A new tender after an edit is the amount to compare. Check the posted refund before treating the difference as money paid.

**Related cases.** Refund price raised by an override. Refund above the price paid.

### Split refunds under the approval limit

**Description.** One customer returns the same item in separate refunds, each held strictly under the manager-approval limit, while the pieces together reach that limit.

**Scenarios.**

- Completed refunds for the same known customer, item, and store fall within 30 minutes. Review on the second or later distinct refund when every piece is positive, every piece is strictly under the approval limit that governed it, the pieces are governed by the same limit, and the sum reaches that limit.
- Against a limit of 50, refunds of 24 and 26 meet the pattern. Refunds of 24 and 25.99 stay under the limit. One refund of 50 is the ordinary approval path.
- Related transaction ids on `return_split_under_threshold` are candidates. Amounts, approval records, and the limit in force on each piece still have to be checked. Duplicate references count once.

**Relevant events.** Completed refunds, and `return_split_under_threshold` where it lists related transactions. The signal is a lead. The posted amounts and the limit decide the pattern.

**Risk indicators.** Repeated below-limit refunds of one item, for one customer at one store, adding up to the limit inside 30 minutes.

**Relevant data.** Customer, item, store, each refund amount, the approval threshold in force for each piece, and the approval record.

**Exceptions.** Separate purchases of the same item produce separate legitimate refunds. A single refund that meets the limit is handled by the normal approval flow.

**Related cases.** No-receipt refunds on newly created customers. Card purchase refunded in cash.

### Card purchase refunded in cash

**Description.** The original sale was paid by card, store policy required the refund to go back to that tender, and the posted refund was cash.

**Scenarios.**

- A signal shows original tender group card and refund tender group cash. Review when the linked sale confirms the card payment, the posted refund confirms cash of at least 100, and no documented exception to the original-tender policy applies.
- Cash is selected and then changed back to card before completion. At settlement the cash watch is cleared. Judge the tender that was posted.
- A tender selection, or a simulated authorization failure, does not establish a settled cash amount.

**Relevant events.** `refund_tender_differs_from_original` with card as the original group and cash as the refund group, the original sale tender, and the posted refund tender.

**Risk indicators.** A posted cash refund of at least 100 against a verified card purchase, where policy required the original tender.

**Relevant data.** Original tender breakdown, posted refund tender and amount, store policy, and any exception. While the original tender breakdown is unavailable, the comparison stays unsettled. Split-tender sales need the card portion identified before the whole refund is treated as a card-to-cash switch.

**Exceptions.** A documented exception, or a return to the original card before completion, accounts for the selection. Choosing cash and then switching back is visible at settlement as the final tender.

**Related cases.** Refunds from different customers paid to one destination. Refund of a purchase made with fraudulent tender. No-receipt credit applied to a new sale.

### Refunds from different customers paid to one destination

**Description.** Settled non-cash refunds for different customers, from different original payment instruments, are paid to the same destination, and that destination is not the instrument the refund was supposed to use.

**Scenarios.**

- Posted non-cash refunds carry stable processor-issued destination references in the same token domain. Review at two settled refunds within seven days when the original customers are distinct, the original instruments are distinct, and both refunds went to the same unauthorized destination.
- The tender type can be the same on every record. Diversion is about the destination reference, not the type label.
- Two legitimate refunds back to one original card do not meet the pattern.

**Relevant events.** `transaction_completed` locates each posted non-cash refund. Destination and original-instrument evidence come from the processor and the original tender records, not from the tender button.

**Risk indicators.** Distinct customers and distinct original instruments converge on one destination that policy did not allow, inside seven days.

**Relevant data.** Processor destination references, original tender records, customer identity on each sale, policy, and allowed exceptions such as a replacement card or a family or business account. Do not collect raw card numbers. Equality of tokens does not identify the person who received the money.

**Exceptions.** Replacement-card mappings, shared household or business accounts, and stated policy exceptions can send more than one legitimate refund to one destination.

**Related cases.** Card purchase refunded in cash. Refund of a purchase made with fraudulent tender. No-receipt refunds on newly created customers.

### Refund of a purchase made with fraudulent tender

**Description.** Goods bought with a payment the processor later confirms as fraudulent are refunded to cash or to store credit that can be transferred.

**Scenarios.**

- A matched sale and a receipt-linked return identify the purchase. Review on one positive posted refund to cash or transferable store credit when the processor confirms fraud on the linked original payment and the refunded line value can be attributed to that payment.
- The refund may be posted before the fraud confirmation. A refund on Monday and a confirmation on Friday become this pattern when the confirmation arrives.
- A simulated authorization failure, a pending dispute, or fraud confirmed on a different payment does not qualify.

**Relevant events.** Matched `sale_lookup_completed`, a receipt-linked return line, the posted refund tender, and the processor fraud confirmation on the original payment.

**Risk indicators.** A settled cash or transferable-credit refund tied to a payment the processor has confirmed as fraudulent.

**Relevant data.** The link from the refund line to the original payment, the confirmation, and the amount attributable to that payment. Split tender needs an allocation before an amount is assigned. Recoveries should be reconciled before the refund is treated as a loss. A blind return does not show whether the original payment was fraudulent.

**Exceptions.** An unresolved dispute is not a fraud confirmation. Fraud on a payment that did not fund the refunded line does not attribute that line.

**Related cases.** Card purchase refunded in cash. Refund without the merchandise. Refunds from different customers paid to one destination.

## Merchandise condition and intake

### Wardrobing

**Description.** Wardrobing is the repeated return of used, non-defective goods that the return policy does not accept in that condition. The customer buys, uses the merchandise, and brings it back.

**Scenarios.**

- A receipt match and a return line identify a candidate. The unit of interest is one settled return of goods inspected as used and non-defective, within seven days of purchase, where policy excludes that condition.
- Review at three distinct qualifying purchases returned by the same known customer inside a rolling 90 days.

**Relevant events.** A receipt match and `return_line_added` only identify the candidate line. Condition comes from intake inspection. Sale time, settlement, and policy come from the sale and the return record.

**Risk indicators.** Three policy-excluded returns of inspected used, non-defective goods, from three purchases, by one known customer, in 90 days, each within seven days of its sale.

**Relevant data.** Original sale time, settled return, inspected condition, and the policy that applies to that condition and item.

**Exceptions.** An item recorded only as opened is not an inspection finding of used, non-defective goods. A satisfaction guarantee, a defect, or an approved exception removes that pair. A short time from sale to return, or a reason code, does not establish that the goods were used. One opened or used item returned within seven days of sale is a weaker history indicator, described under customer history, and is not this pattern by itself.

**Related cases.** Refund without the merchandise. Customer history indicators.

### Refund without the merchandise

**Description.** A refund is settled under a policy that requires the goods to come back, and the intake record does not account for every refunded unit by the intake deadline.

**Scenarios.**

- A return line is added and the transaction completes. For a settled refund that required physical intake, the refund line is joined to the receiving or disposition record. Review when a reconciled, complete intake ledger still shows at least one refunded unit unaccounted for and the refund value of the gap is at least 50.
- Two units refunded at 50 each, with one unit received, leave 50 unaccounted for.

**Relevant events.** `return_line_added` and `transaction_completed` identify the candidate. Intake, disposal, vendor shipment, and returnless-refund exceptions live in the receiving and disposition records.

**Risk indicators.** At the intake deadline, the intake ledger is complete and reconciled, and at least 50 of refunded value still has no unit.

**Relevant data.** Policy on whether intake was required, the refund line, quantities and values, and the disposition of each unit.

**Exceptions.** A documented disposal, a vendor shipment, or a returnless-refund exception accounts for the quantity it covers. A late inventory feed, or no shared key between the refund and the intake ledger, leaves the result unsettled. A blind return does not show whether the goods were received.

**Related cases.** Wardrobing. Ticket switching and empty-box returns. Same purchase refunded more than once.

### Ticket switching and empty-box returns

**Description.** The item the register looked up, or the item claimed from a receipt, is not the item presented. Typical forms are a higher-priced ticket on cheaper goods, a substitute item, and a box that does not contain the claimed merchandise.

**Scenarios.**

- A product lookup records the item the code resolved to. Selecting a line from a receipt records the purchase being claimed. Neither records the physical item in hand.
- A lookup that misses, followed by a cheaper item, can be a corrected scan.

**Relevant events.** `product_lookup_completed` and receipt line selection. They identify the code or the claimed purchase.

**Risk indicators.** None that settle the case from register events alone.

**Relevant data.** A verified physical item number, serial, or intake inspection tied to the return line.

**Exceptions.** A corrected scan after a lookup miss is an ordinary recovery from a bad read.

**Related cases.** Refund without the merchandise. Merchandise that never reaches the scanner. Refund above the price paid.

### Merchandise that never reaches the scanner

**Description.** Goods leave with a customer without being scanned onto the basket. Register events record scans and lines that were entered. They do not record goods that never reached the scanner.

**Scenarios.**

- `product_scan_submitted` records an input. `sale_line_added` records a line. There is no event for an item that bypassed both.

**Relevant events.** Scan and sale-line events show what was entered. They do not show what was not entered.

**Risk indicators.** A low number of scans cannot be judged on its own. There is no count in the event stream of the goods that should have been scanned.

**Relevant data.** An independent item count, inventory evidence, or an incident record tied to that basket.

**Exceptions.** Ordinary baskets vary widely in size. Scan count without a count of the goods is not a shortage.

**Related cases.** Manually keyed sale with a large reduction. Ticket switching and empty-box returns.

## Employee activity and cash

These patterns concern the register, the drawer, and the till. Several of them can appear on sales as well as returns. A matching pattern is a reason to review the journal and the cash count. It does not, by itself, establish a cash loss.

### Cancelled transaction after the drawer opens

**Description.** The drawer is opened and the basket is then cancelled, with lines still on it. Repeated pairs from the same operator and till are the pattern.

**Scenarios.**

- The drawer opens and, on the same transaction, the transaction is cancelled while the cart or the return still has lines.
- Review on the third distinct transaction with that sequence for the same operator and till within 60 minutes. Keep the transaction references for journal review.
- A completed transaction, and a cancellation of a different basket, are not a pair.

**Relevant events.** `cash_drawer_opened` and `transaction_cancelled` with a cart line count or a return line count above zero, on the same transaction. The recorded drawer open may be simulated. A simulated open shows that the simulation recorded an open.

**Risk indicators.** Three drawer-then-cancel pairs, same operator and till, within 60 minutes. Two pairs are a weaker observation.

**Relevant data.** Operator, till, the transactions, and whether each open and each cancellation belong to the same basket. One transaction is one pair, even if both a drawer-then-cancel sequence and a cancellation summary were recorded for it. A drawer opening on a neighbouring sale is not part of the pair.

**Exceptions.** Cancelling a real basket after the drawer has opened happens in ordinary recovery from a mistake. The register sequence does not establish that cash left the drawer.

**Related cases.** No-sale drawer activity and a short till. Quick void of a completed cash sale.

### Quick void of a completed cash sale

**Description.** A completed cash sale is voided within about two minutes, and the same operator does it again. The void is its own transaction and points back at the sale it reverses.

**Scenarios.**

- Each post-void joins to an original completed cash sale. The original amount is at least 50, and the void falls from 0 to 120 seconds after completion, including both ends.
- Review on the second distinct voided sale for the same voiding operator and store within 60 minutes.

**Relevant events.** `post_void` linked by the voided transaction id to the completed cash sale. The void carries its own transaction id.

**Risk indicators.** Two cash sales of at least 50, each voided within two minutes of completion, by one operator in one store inside an hour.

**Relevant data.** The original sale, its tender and amount, the void time, the void reason, the approver, and any replacement sale in the journal.

**Exceptions.** Read the original sale, the void reason, the approver, and any corrected sale together. A void that reverses an honest mistake and is followed by a corrected sale can produce the same timing.

**Related cases.** Cancelled transaction after the drawer opens. No-sale drawer activity and a short till.

### No-sale drawer activity and a short till

**Description.** The drawer is opened repeatedly without a completed sale, or transactions are cancelled after the drawer opens, and the next cash count for that till assignment is short.

**Scenarios.**

- At least three distinct no-sale transactions on one till within 60 minutes record the drawer as opened, or at least three distinct cancellations in that window record a cancel after the drawer was open.
- The next cash till reconciliation for the same till assignment shows a shortage of at least 20 (`declared amount − expected amount` is −20 or lower).
- An overage of 20 does not meet the shortage condition.

**Relevant events.** `no_sale_drawer_open` with the drawer opened, or `transaction_cancel_after_drawer` after a drawer open, then `till_reconcile` for cash on that till assignment.

**Risk indicators.** The repeated opens or post-drawer cancellations, followed by a cash shortage of at least 20 on the same assignment.

**Relevant data.** Till assignment, the no-sale or cancellation transactions, declared and expected cash, and the reason recorded for each open. A till reassignment breaks the link to the later count. Where the cancelled-after-drawer pattern also matches, keep both observations on the same activity.

**Exceptions.** Opening the drawer to make change is a stated reason on some no-sales. The cash count can be wrong. A simulated drawer flag shows a simulation, not a counted shortage.

**Related cases.** Cancelled transaction after the drawer opens. Payout or safe-drop discrepancy and a short till. Quick void of a completed cash sale.

### Payout or safe-drop discrepancy and a short till

**Description.** Cash leaves the till through a payout above its authorization, or through a safe drop below the amount expected, and a later cash count on the same assignment is also short.

**Scenarios.**

- A payout whose amount exceeds the authorized amount by at least 25, or a safe drop whose declared amount is at least 25 below the expected amount.
- A later cash reconciliation, in the same till assignment and business date, is short by at least 25.
- A payout of 75 against an authorization of 50, and a later count of 475 against 500 expected, meets both sides. An exact deposit, or an overage, does not.

**Relevant events.** `paid_out`, `safe_drop`, and a later cash `till_reconcile` on that assignment.

**Risk indicators.** An unauthorized payout gap of at least 25, or a short drop of at least 25, followed by a cash shortage of at least 25 the same day on the same assignment.

**Relevant data.** Authorized or expected amount, declared or paid amount, the control record those figures come from, and the later till count. The payout or drop discrepancy and the till shortage may be the same money. Report the two amounts separately.

**Exceptions.** An exact drop or a till overage fails the corresponding side of the pattern. The authorization and the expected deposit have to be checked against the control record before the variance is treated as missing cash.

**Related cases.** No-sale drawer activity and a short till.

### Repeated markdowns by the same cashier and approver

**Description.** The same cashier and the same approving user repeatedly mark down posted sales by a large share of the original price.

**Scenarios.**

- On a posted sale, a price override or a manual discount reduces a positive original amount by at least 25 percent.
- Review at three distinct qualifying sales for the same verified operator and the same approving user, in one store, on one business date. Several discounts on one sale count as one sale.
- Automatic promotions are outside this pattern.

**Relevant events.** Posted `price_override` or `manual_discount_applied`, with operator and approving user.

**Risk indicators.** Three large manual reductions in one day, same store, same cashier, same approver.

**Relevant data.** Operator, approver, item, original amount, reduced amount, and reason code. Automatic promotions are excluded. A missing approver does not establish a cashier-and-approver pair.

**Exceptions.** The two people may be paired because of the roster, not because of the markdowns. Reason codes and authorized price matches can explain the reductions. Compare those before reading the pair as coordination.

**Related cases.** Refund price raised by an override. Refund above the price paid. Manually keyed sale with a large reduction.

### Manually keyed sale with a large reduction

**Description.** A completed sale is entered mostly by keying rather than scanning, and a line is then voided or cut by a large amount before tender. The combination is associated with sweethearting, where merchandise is rung and then removed from the ticket while the goods still leave with the customer. The events show the entry method and the reduction. They do not show who left with the goods.

**Scenarios.**

- On a completed sale, count keyed entries and scanned entries. The review pattern is 10 or more entries, keyed entries at least 60 percent of keyed plus scanned, and either a line void before tender or a quantity cut that lowers one line by at least 50.
- Six keyed and four scanned, with a removal of 50, meets the pattern. Five keyed and five scanned misses the share. A removal under 50 misses the amount. A cancelled sale is not a completed sale.

**Relevant events.** `item_keyed`, `item_scan`, `line_void` before tender, and `quantity_change` that reduces a line.

**Risk indicators.** A high share of manual entry on a completed sale, together with one large line removal.

**Relevant data.** Keyed count, scanned count, the void or the quantity change, and the amount removed. The share uses keyed divided by keyed plus scanned.

**Exceptions.** Some merchandise is keyed because it has no scannable code. A scanner outage produces a keyed basket. A double scan that is corrected produces a void or a quantity cut on an honest sale.

**Related cases.** Merchandise that never reaches the scanner. Repeated markdowns by the same cashier and approver. Quick void of a completed cash sale.

### Training mode during busy hours

**Description.** Training mode is entered during the store's configured peak hours. That is context for a register review. It is not a fraud pattern on its own.

**Relevant events.** `training_mode_enter` with the peak-window flag set. The event can carry no transaction id. Peak is the store's configured local hours, not a clock derived from the event timestamp.

**Relevant data.** Register, store local hour, the peak-hour configuration, and the training record. Confirm those before linking other activity on the register to the training session.

**Exceptions.** A scheduled training session can fall at peak. Sales rung in training stay out of financial exposure.

## Customer history indicators

These are patterns in a known customer's completed returns. They are reasons to look at the return more closely. They are not separate fraud schemes, and a stack of them is still not a finding of fraud.

Pending, cancelled, and denied returns are left out of the completed-return counts below. The current return is not one of the prior returns.

- **High value.** The refund total is at least 200.
- **Opened or used item returned quickly.** The return is at or after the sale and at most seven days later, and a line is recorded as opened or used. Missing times, or a return time before the sale, skip this comparison. An "opened" flag is not the inspection finding used for wardrobing.
- **Frequent completed returns.** The customer has at least three prior completed returns in 90 days.
- **Repeat item.** The customer has at least one prior completed return of the same item. That count uses all prior completed returns for the customer, not only the 90-day window.
- **Refund large for this customer.** The customer has at least three prior completed refunds, and the current refund is at least twice the median of those refunds. With fewer than three prior refunds, the comparison is not made. History on unrelated items isolates the amount question from a repeat of the same item.

**Related cases.** Wardrobing. Split refunds under the approval limit. Refund of an item not in purchase history.
