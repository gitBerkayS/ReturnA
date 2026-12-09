/*
 * Sends the register's local events to PosSim's activity log, POST /api/v1/pos-events.
 *
 * PosSim stores these as client-reported evidence only: they do not score, approve or block
 * a return (risk comes from the return endpoints). So this runs in the background, nothing
 * waits for it, and a failure never stops the register.
 *
 * PosSim validates every event against its 70-event catalog and rejects a whole batch if one
 * event is wrong. This file holds a copy of that catalog (PosEventCatalog.java and
 * PosEventValidator.java) and converts each local event into a catalog envelope. Events that
 * are not in the catalog, or that do not fit it, stay local and are counted as skipped.
 */
(function () {
  'use strict';

  const OUTBOX_KEY = 'fake-pos.possim-outbox.v1';
  const MAX_BATCH = 100;
  const MAX_QUEUE = 2000;
  const DEBOUNCE_MS = 1500;
  const ACTOR = Object.freeze({ id: null, role: 'cashier', identitySource: 'demo-placeholder-not-authenticated' });
  const REDACTED_FIELDS = ['customer_form', 'comment', 'PIN', 'card', 'serial', 'ticket', 'barcode'];
  const FIELD_NAME = /^[A-Za-z][A-Za-z0-9_]{0,63}$/;

  // ---- Catalog: event -> fields. Kinds: T token, X text, E enum, I integer, B boolean,
  // M money >= 0, MA money, Q quantity >= 0, QP quantity > 0, D date, N field names,
  // ITEMS confirmed items, REL related transaction ids. A field ending in ? is optional.
  const f = (json, kind, extra) => Object.assign({ json: json.replace(/\?$/, ''), kind, required: !json.endsWith('?') }, extra || {});
  const T = (j, max) => f(j, 'T', { max: max || 64 });
  const X = (j, max) => f(j, 'X', { max: max || 64 });
  const E = (j, ...allowed) => f(j, 'E', { allowed, max: 64 });
  const I = j => f(j, 'I');
  const B = j => f(j, 'B');
  const M = j => f(j, 'M');
  const MA = j => f(j, 'MA');
  const Q = j => f(j, 'Q');
  const QP = j => f(j, 'QP');
  const D = j => f(j, 'D');
  const N = j => f(j, 'N');
  const LOOKUP = ['transaction_barcode', 'ticket_details', 'payment_card', 'serial_number'];

  const CATALOG = {
    return_started: [T('returnPath')],
    screen_transition: [X('from'), X('to')],
    return_mode_exited: [B('returnLinesRemainInTransaction')],
    transaction_cancelled: [I('cartLineCount'), I('returnLineCount')],
    return_session_ended: [E('status', 'cancelled', 'completed', 'interrupted'), X('reason')],
    return_session_interrupted: [E('reason', 'cashier_cancelled_transaction', 'simulation_restarted', 'page_closed_or_reloaded', 'previous_page_ended_without_close', 'new_return_started_before_previous_closed')],
    simulation_restarted: [I('cartLineCount')],
    event_history_exported: [I('exportedEventCount')],
    customer_search_submitted: [N('criteriaFields'), X('country')],
    customer_search_completed: [N('criteriaFields'), X('country'), I('resultCount')],
    customer_result_selected: [T('customerId'), I('resultIndex')],
    customer_profile_viewed: [T('customerId'), I('activityCount')],
    customer_attached: [T('customerId')],
    customer_created: [T('customerId'), X('country'), B('createdFromReturnFlow')],
    customer_search_country_changed: [X('before'), X('after')],
    proof_type_selected: [E('choice', 'receipt_or_other_proof', 'blind_return')],
    sale_lookup_submitted: [E('lookupMethod', ...LOOKUP), N('fieldsPresent')],
    sale_lookup_rejected: [E('lookupMethod', ...LOOKUP), E('reason', 'partial_ticket_details', 'invalid_card_lookup_input', 'missing_lookup_criteria')],
    sale_lookup_completed: [E('lookupMethod', ...LOOKUP), E('result', 'match', 'no_match'), T('receiptId?'), I('receiptAgeDays?'), I('eligibleLineCount?')],
    receipt_customer_mismatch: [T('receiptId'), T('attachedCustomerId')],
    receipt_return_blocked: [T('receiptId'), E('reason', 'all_lines_already_returned')],
    return_window_override_requested: [T('receiptId'), I('receiptAgeDays'), I('windowDays')],
    return_window_override_result: [T('receiptId'), E('result', 'approved', 'rejected'), E('verification', 'demo_pin')],
    product_scan_submitted: [I('queryLength'), X('screen')],
    product_lookup_completed: [E('result', 'match', 'no_match'), T('itemId?'), Q('unitPrice?'), I('queryLength?')],
    sale_line_added: [T('itemId'), QP('quantity'), Q('unitPrice')],
    purchase_history_match: [T('itemId'), T('customerId')],
    purchase_history_miss: [T('itemId'), T('customerId'), B('confirmationRequired')],
    not_in_history_return_confirmed: [T('itemId'), B('confirmed')],
    receipt_item_selection_changed: [T('receiptId'), T('itemId'), B('selected')],
    receipt_item_selected_by_id: [T('receiptId'), T('itemId')],
    receipt_return_selection_mode: [E('mode', 'selected_lines', 'all_eligible_lines'), I('selectedLineCount')],
    receipt_quantity_validation_failed: [T('receiptId'), T('itemId'), QP('requestedQuantity'), Q('maximumEligible')],
    receipt_return_quantities_confirmed: [T('receiptId'), f('items', 'ITEMS'), Q('totalQuantity')],
    return_reason_option_selected: [T('reasonCode')],
    return_reason_selected: [T('reasonCode'), T('itemId'), T('returnPath')],
    return_comment_saved: [T('itemId'), B('provided'), I('characterCount'), B('commentTextCaptured')],
    price_lookup_completed: [T('itemId'), T('result', 32), Q('unitPrice?')],
    price_override_rejected: [T('itemId'), E('reason', 'non_positive_price')],
    price_override_applied: [T('itemId'), Q('beforeUnitPrice'), Q('afterUnitPrice'), MA('changeAmount'), B('justificationCaptured')],
    return_line_added: [T('itemId'), QP('quantity'), Q('unitRefundPrice'), T('priceSource?'), T('reasonCode?'), T('returnPath?'), T('receiptId?')],
    tender_started: [I('returnLineCount'), M('refundAmount')],
    tender_option_selected: [T('tenderType', 32)],
    tender_authorization_result: [T('tenderType', 32), E('result', 'simulated_failure')],
    cash_tender_validation_failed: [E('reason', 'amount_not_positive', 'amount_below_total'), M('amountEntered?'), M('totalDue?')],
    cash_tender_amount_accepted: [M('amount'), M('change'), M('refundAmount')],
    receipt_method_selected: [E('method', 'email', 'print')],
    cash_drawer_opened: [B('simulated')],
    transaction_completed: [I('returnLineCount'), M('refundAmount'), T('tenderType', 32)],
    field_edited: [T('field'), I('editNumberForField'), X('inputType', 32), B('valueRedacted'), Q('before?'), Q('after?'), I('beforeLength?'), I('afterLength?')],
    selection_changed: [T('field'), X('before?', 256), X('after?', 256), B('valueRedacted'), I('editNumberForField')],
    ui_control_activated: 'CONTROL',
    ui_shortcut_activated: [T('key', 32), T('action')],
    ui_keyboard_action: [T('key', 32), E('action', 'submit_active_screen')],
    item_keyed: [T('itemId'), QP('quantity'), Q('unitPrice'), E('entryMethod', 'keyed'), T('xstoreTable'), T('poslogEntry', 32)],
    item_scan: [T('itemId'), QP('quantity'), Q('unitPrice'), E('entryMethod', 'scan'), T('xstoreTable'), T('poslogEntry', 32)],
    line_void: [T('itemId'), QP('quantity'), M('originalAmount'), M('finalAmount'), T('reasonCode'), T('position', 32), I('lineSequence'), T('xstoreColumn', 128), T('rtlog')],
    quantity_change: [T('itemId'), Q('beforeQuantity'), Q('afterQuantity'), E('direction', 'reduced', 'increased'), Q('unitPrice'), M('originalAmount'), M('finalAmount'), T('xstoreTable')],
    blind_return: [T('returnPath'), T('itemId'), QP('quantity'), T('reasonCode'), M('originalAmount'), M('finalAmount'), T('receiptId?'), T('originalStoreId?', 32), T('originalWorkstationId?', 32), D('originalBusinessDate?'), I('originalTransSeq?'), T('xstoreColumn', 128), T('rtlogItemStatus', 8)],
    refund_tender_differs_from_original: [T('returnPath'), T('receiptId'), T('originalStoreId', 32), T('originalWorkstationId', 32), D('originalBusinessDate'), I('originalTransSeq'), T('originalTenderType', 32), T('originalResaTenderGroup', 16), T('refundTenderType', 32), T('refundResaTenderGroup', 16), M('originalAmount'), M('finalAmount'), T('rtlog')],
    return_split_under_threshold: [T('itemId'), T('customerId'), M('refundAmount'), M('managerApprovalThreshold'), B('underThreshold'), I('splitIndex'), M('originalAmount'), M('finalAmount'), f('relatedTransactionIds', 'REL')],
    price_override: [T('itemId'), T('reasonCode'), M('originalAmount'), M('finalAmount'), MA('changeAmount'), Q('beforeUnitPrice'), Q('afterUnitPrice'), T('xstoreTable'), T('rtlog')],
    manual_discount_applied: [T('itemId'), T('reasonCode'), T('discountType', 32), M('originalAmount'), M('finalAmount'), MA('changeAmount'), T('xstoreTable'), T('rtlog')],
    post_void: [T('voidedTransactionId'), I('voidedTransSeq'), T('originalTenderType', 32), T('originalResaTenderGroup', 16), M('originalAmount'), M('finalAmount'), E('reasonCode', 'PV1', 'PV2', 'PV3'), I('elapsedSecondsAfterComplete'), T('xstoreTransTypCode', 32), T('rtlog')],
    transaction_cancel_after_drawer: [I('cartLineCount'), I('returnLineCount'), M('originalAmount'), M('finalAmount'), B('afterDrawerOpen'), B('afterReceiptPrintAttempt'), T('reasonCode'), T('xstoreTransStatCode', 32), T('rtlog')],
    no_sale_drawer_open: [T('reasonCode'), B('drawerOpened'), B('simulated'), T('xstoreTransTypCode', 32), T('rtlog')],
    training_mode_enter: [E('mode', 'enter'), I('storeLocalHour'), B('peakWindow'), T('xstoreTransTypCode', 32), T('rtlog')],
    paid_out: [T('reasonCode'), M('amount'), M('authorizedAmount'), MA('variance'), T('xstoreTransTypCode', 32), T('rtlog')],
    safe_drop: [T('reasonCode'), M('expectedAmount'), M('declaredAmount'), M('amount'), MA('variance'), T('xstoreTransTypCode', 32), T('rtlog')],
    till_reconcile: [T('tenderType', 32), T('resaTenderGroup', 16), M('expectedAmount'), M('declaredAmount'), MA('variance'), T('xstoreTable'), T('rtlog')],
  };

  // ---- Value checks, matching PosEventValidator.
  class Skip extends Error {}
  const fail = msg => { throw new Skip(msg); };
  const isBlank = v => v == null || (typeof v === 'string' && v.trim() === '');
  function text(v, path, max) {
    if (typeof v === 'number' && Number.isFinite(v)) v = String(v);
    if (typeof v !== 'string') fail(path + ' must be a string');
    if (!v.trim()) fail(path + ' is blank');
    if (v.length > max) fail(path + ' is too long');
    if (/[\u0000-\u001f\u007f-\u009f]/.test(v)) fail(path + ' has a control character');
    return v;
  }
  function token(v, path, max) { v = text(v, path, max); if (/\s/.test(v)) fail(path + ' has whitespace'); return v; }
  function num(v, path) {
    if (typeof v === 'string' && v.trim() !== '' && Number.isFinite(Number(v))) v = Number(v);
    if (typeof v !== 'number' || !Number.isFinite(v)) fail(path + ' must be a number');
    return v;
  }
  function scaled(v, path, scale) {
    v = num(v, path);
    const factor = Math.pow(10, scale), r = Math.round(v * factor) / factor;
    if (Math.abs(r - v) > 1e-9) fail(path + ' has too many decimal places');
    return r;
  }
  function whole(v, path) { v = num(v, path); if (!Number.isInteger(v) || v < 0) fail(path + ' must be a whole number'); return v; }
  function value(field, v, path) {
    switch (field.kind) {
      case 'T': return token(v, path, field.max);
      case 'X': return text(v, path, field.max);
      case 'E': { const t = token(v, path, field.max); if (!field.allowed.includes(t)) fail(path + ' is not an allowed value'); return t; }
      case 'I': { const n = whole(v, path); if (n > 2147483647) fail(path + ' is too large'); return n; }
      case 'B': if (typeof v !== 'boolean') fail(path + ' must be a boolean'); return v;
      case 'M': case 'MA': { const n = scaled(v, path, 2); if (field.kind === 'M' && n < 0) fail(path + ' cannot be negative'); return n; }
      case 'Q': case 'QP': { const n = scaled(v, path, 4); if (n < 0 || (field.kind === 'QP' && n === 0)) fail(path + ' is out of range'); return n; }
      case 'D': if (typeof v !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(v) || isNaN(Date.parse(v + 'T00:00:00Z'))) fail(path + ' must be a date'); return v;
      case 'N': {
        if (!Array.isArray(v) || v.length > 50) fail(path + ' must be a list of field names');
        v.forEach(n => { if (typeof n !== 'string' || !FIELD_NAME.test(n)) fail(path + ' must name fields'); });
        if (new Set(v).size !== v.length) fail(path + ' has a duplicate');
        return v.slice();
      }
      case 'ITEMS':
        if (!Array.isArray(v) || !v.length || v.length > 50) fail(path + ' must list items');
        return v.map((it, i) => ({ itemId: token(it && it.itemId, path + '[' + i + '].itemId', 64), quantity: value({ kind: 'QP' }, it && it.quantity, path + '[' + i + '].quantity') }));
      case 'REL':
        if (!Array.isArray(v) || !v.length || v.length > 50) fail(path + ' must list transactions');
        return v.map((id, i) => token(id, path + '[' + i + ']', 64));
    }
    fail('unknown kind ' + field.kind);
  }

  // ---- Local details that are named or shaped differently from the catalog.
  function redactedField(id) {
    if (/^f_|^cust/i.test(id)) return 'customer_form';
    if (/comment/i.test(id)) return 'comment';
    if (/pin/i.test(id)) return 'PIN';
    if (/card/i.test(id)) return 'card';
    if (/serial/i.test(id)) return 'serial';
    if (/ticket/i.test(id)) return 'ticket';
    if (/barcode/i.test(id)) return 'barcode';
    return null;
  }
  const INTERRUPT_REASONS = { 'A new return was started before the previous return session was closed.': 'new_return_started_before_previous_closed' };
  const ADJUST = {
    return_session_interrupted: d => Object.assign({}, d, { reason: INTERRUPT_REASONS[d.reason] || d.reason }),
    field_edited: d => {
      if (/password/i.test(String(d.field))) fail('password fields are never sent');
      const out = Object.assign({}, d, { inputType: d.inputType || 'unknown' });
      if (d.valueRedacted) {
        out.field = redactedField(String(d.field)) || fail('redacted field ' + d.field + ' has no catalog name');
        delete out.before; delete out.after;
      } else {
        out.before = isBlank(d.before) ? 0 : d.before;
        out.after = isBlank(d.after) ? 0 : d.after;
        delete out.beforeLength; delete out.afterLength;
      }
      return out;
    },
    sale_lookup_completed: d => {
      const out = Object.assign({}, d);
      if (d.result !== 'match') { delete out.receiptId; delete out.receiptAgeDays; delete out.eligibleLineCount; }
      return out;
    },
    product_lookup_completed: d => {
      const out = Object.assign({}, d);
      if (d.result === 'match') delete out.queryLength; else { delete out.itemId; delete out.unitPrice; }
      return out;
    },
    cash_tender_validation_failed: d => {
      const out = Object.assign({}, d);
      if (d.reason !== 'amount_below_total') { delete out.amountEntered; delete out.totalDue; }
      return out;
    },
  };

  // ---- Cross-field rules the server checks (PosEventValidator.applyRules).
  const near = (a, b) => Math.abs(a - b) < 0.005;
  function rules(name, d, intent) {
    const need = (k, when) => { if (d[k] == null) fail('details.' + k + ' is required ' + when); };
    const none = (k, when) => { if (d[k] != null) fail('details.' + k + ' is not accepted ' + when); };
    switch (name) {
      case 'sale_lookup_completed':
        ['receiptId', 'receiptAgeDays', 'eligibleLineCount'].forEach(k => d.result === 'match' ? need(k, 'on a match') : none(k, 'on no_match'));
        break;
      case 'field_edited':
        if (d.valueRedacted) {
          if (!REDACTED_FIELDS.includes(d.field)) fail('details.field is not an allowed redacted field');
          need('beforeLength', 'when redacted'); need('afterLength', 'when redacted');
        } else {
          if (REDACTED_FIELDS.includes(d.field)) fail('details.valueRedacted must be true');
          need('before', 'when not redacted'); need('after', 'when not redacted');
        }
        break;
      case 'selection_changed':
        if (d.valueRedacted) { none('before', 'when redacted'); none('after', 'when redacted'); } else { need('before', 'when not redacted'); need('after', 'when not redacted'); }
        break;
      case 'receipt_return_quantities_confirmed':
        if (!near(d.items.reduce((a, i) => a + i.quantity, 0), d.totalQuantity)) fail('details.totalQuantity must equal the sum of items');
        break;
      case 'item_keyed': case 'item_scan':
        if (intent.entryMethod !== d.entryMethod) fail('intent.entryMethod must match details.entryMethod');
        break;
      case 'quantity_change':
        if (!((d.afterQuantity < d.beforeQuantity && d.direction === 'reduced') || (d.afterQuantity > d.beforeQuantity && d.direction === 'increased'))) fail('details.direction does not match the quantities');
        break;
      case 'return_split_under_threshold':
        if (!(d.managerApprovalThreshold > 0) || (d.refundAmount < d.managerApprovalThreshold) !== d.underThreshold) fail('details.underThreshold does not match the amounts');
        break;
      case 'price_override': case 'manual_discount_applied':
        if (!near(d.changeAmount, d.finalAmount - d.originalAmount)) fail('details.changeAmount must equal finalAmount - originalAmount');
        break;
      case 'paid_out':
        if (!near(d.variance, d.amount - d.authorizedAmount)) fail('details.variance must equal amount - authorizedAmount');
        break;
      case 'safe_drop': case 'till_reconcile':
        if (!near(d.variance, d.declaredAmount - d.expectedAmount)) fail('details.variance must equal declaredAmount - expectedAmount');
        break;
      case 'return_comment_saved': if (d.commentTextCaptured) fail('details.commentTextCaptured must be false'); break;
      case 'price_override_applied': if (d.justificationCaptured) fail('details.justificationCaptured must be false'); break;
      case 'cash_drawer_opened': case 'no_sale_drawer_open': if (d.simulated !== true) fail('details.simulated must be true'); break;
      case 'training_mode_enter': if (d.storeLocalHour > 23) fail('details.storeLocalHour must be 0 to 23'); break;
    }
  }

  function details(name, raw) {
    const spec = CATALOG[name];
    const src = ADJUST[name] ? ADJUST[name](raw || {}) : (raw || {});
    if (spec === 'CONTROL') {
      const c = src.control || {};
      const id = token(c.controlId, 'details.control.controlId', 64);
      return {
        control: { controlId: id, label: text(isBlank(c.label) ? id : String(c.label).slice(0, 128), 'details.control.label', 128) },
        inputMethod: text(src.inputMethod || 'pointer', 'details.inputMethod', 32),
        screen: text(src.screen || 'unknown', 'details.screen', 64),
      };
    }
    const out = {};
    spec.forEach(field => {
      const v = src[field.json];
      if (v == null) { if (field.required) fail('details.' + field.json + ' is missing'); return; }
      out[field.json] = value(field, v, 'details.' + field.json);
    });
    return out;
  }

  const ENTRY = { item_scan: 'scan', item_keyed: 'keyed', field_edited: 'keyed', product_scan_submitted: 'scan', ui_shortcut_activated: 'shortcut', ui_keyboard_action: 'shortcut' };
  const ymd = d => d.getFullYear() + '-' + String(d.getMonth() + 1).padStart(2, '0') + '-' + String(d.getDate()).padStart(2, '0');

  // Convert one local event to a catalog envelope. Throws Skip when it cannot be sent.
  function toEnvelope(ev, link) {
    const name = ev.type;
    if (!CATALOG[name]) fail('not in the PosSim catalog');
    if (ev.details && ev.details.trainingMode) fail('training transactions are not sent');
    const reg = link.register;
    const businessDate = ymd(new Date(ev.occurredAt));
    const transSeq = Number.isInteger(Number(ev.transactionId)) && ev.transactionId !== null && ev.transactionId !== '' ? Number(ev.transactionId) : null;
    const intent = { action: name.toUpperCase(), entryMethod: ENTRY[name] || 'selected' };
    const d = details(name, ev.details);
    rules(name, d, intent);
    const env = {
      event: name,
      eventId: token(ev.eventId, 'eventId', 128),
      occurredAt: ev.occurredAt,
      sequence: whole(ev.sequence, 'sequence'),
      returnSessionId: ev.returnSessionId ? token(ev.returnSessionId, 'returnSessionId', 64) : null,
      returnSequence: ev.returnSessionId && Number.isInteger(ev.returnSequence) ? ev.returnSequence : null,
      transactionId: transSeq == null ? null : [reg.storeId, reg.workstationId, businessDate.replace(/-/g, ''), transSeq].join('-'),
      operatorId: token(link.operatorId, 'operatorId', 64),
      approvingUserId: null,
      actor: Object.assign({}, ACTOR),
      register: { organizationId: reg.organizationId, storeId: reg.storeId, workstationId: reg.workstationId, businessDate, tillId: reg.tillId, transSeq },
      intent,
      screen: text(ev.screen || 'unknown', 'screen', 64),
      source: 'pos',
      details: d,
      persisted: !!ev.persisted,
    };
    if (link.returnId) env.returnId = link.returnId;
    return env;
  }

  // ---- Outbox. Each entry keeps the employee who was signed in when the event happened,
  // and is only sent on that employee's PosSim session (PosSim records the session employee).
  let ctx = { enabled: () => false, operatorId: () => null, register: () => null, returnId: () => null, send: null, log: () => {} };
  let outbox = loadOutbox();
  let timer = null, sending = null, suspended = false, retryMs = 0, hooked = false;
  const stats = { sent: 0, duplicates: 0, rejected: 0, skipped: 0, skippedBy: {}, lastError: null };
  const reported = new Set();

  function loadOutbox() {
    try { const v = JSON.parse(window.localStorage.getItem(OUTBOX_KEY) || '[]'); return Array.isArray(v) ? v : []; } catch (_) { return []; }
  }
  function saveOutbox() { try { window.localStorage.setItem(OUTBOX_KEY, JSON.stringify(outbox)); } catch (_) { /* memory copy still sends */ } }
  function skip(reason) { stats.skipped++; stats.skippedBy[reason] = (stats.skippedBy[reason] || 0) + 1; }
  function reportOnce(key, msg) { if (reported.has(key)) return; reported.add(key); try { ctx.log(msg); } catch (_) { /* ignore */ } }

  function capture(ev) {
    if (!ctx.enabled()) return;
    const operatorId = ctx.operatorId();
    if (!operatorId) { skip('not signed on to PosSim'); return; }
    let env;
    try {
      env = toEnvelope(ev, { operatorId: String(operatorId), register: ctx.register(), returnId: ctx.returnId() });
    } catch (e) {
      if (!(e instanceof Skip)) throw e;
      skip(ev.type + ': ' + e.message);
      return;
    }
    outbox.push({ operatorId: String(operatorId), env });
    if (outbox.length > MAX_QUEUE) { const dropped = outbox.splice(0, outbox.length - MAX_QUEUE).length; skip('outbox full (' + dropped + ' oldest dropped)'); }
    saveOutbox();
    schedule(DEBOUNCE_MS);
  }

  function schedule(ms) {
    if (timer) return;
    timer = setTimeout(() => { timer = null; flush(); }, Math.max(ms, retryMs));
  }

  function remove(entries) {
    const ids = new Set(entries.map(e => e.env.eventId));
    outbox = outbox.filter(e => !ids.has(e.env.eventId));
    saveOutbox();
  }

  // POST one chunk. A 400 or 409 rejects the whole batch, so split it to find the event at fault.
  async function post(entries) {
    try {
      const res = await ctx.send(entries.map(e => e.env));
      (res && res.events || []).forEach(r => { if (r.duplicate) stats.duplicates++; else stats.sent++; });
      remove(entries);
      return true;
    } catch (err) {
      const status = err && err.status;
      if (status === 400 || status === 409 || status === 413) {
        if (entries.length > 1) {
          const mid = Math.ceil(entries.length / 2);
          const a = await post(entries.slice(0, mid));
          const b = await post(entries.slice(mid));
          return a && b;
        }
        stats.rejected++;
        stats.lastError = entries[0].env.event + ': ' + (err.message || status);
        reportOnce('rej:' + entries[0].env.event, 'PosSim did not store a ' + entries[0].env.event + ' event (' + (err.message || status) + '). It stays in the local history only.');
        remove(entries);
        return true;
      }
      stats.lastError = (err && err.message) || 'network error';
      if (status === 401 || status === 403) reportOnce('auth', 'Events are waiting: the PosSim session cannot send them right now. They are sent after the next sign on.');
      throw err;
    }
  }

  // operatorId: send for this employee instead of the one signed in now (used while signing off).
  function flush(operatorId) {
    if (sending) return sending;
    if (suspended || !ctx.send || !ctx.enabled()) return Promise.resolve();
    const current = operatorId || ctx.operatorId();
    const me = current && String(current);
    const ready = outbox.filter(e => e.operatorId === me);
    if (!ready.length) return Promise.resolve();
    sending = (async () => {
      try {
        for (let i = 0; i < ready.length; i += MAX_BATCH) await post(ready.slice(i, i + MAX_BATCH));
        retryMs = 0;
      } catch (err) {
        retryMs = Math.min(retryMs ? retryMs * 2 : 5000, 120000);
        if (!(err && (err.status === 401 || err.status === 403))) schedule(retryMs);
      } finally {
        sending = null;
      }
    })();
    return sending;
  }

  // Send what is queued now, waiting at most maxMs. Used before the session changes.
  async function flushNow(maxMs, operatorId) {
    const deadline = new Promise(r => setTimeout(r, maxMs || 2000));
    const drain = (async () => { if (sending) await sending.catch(() => {}); await flush(operatorId); })().catch(() => {});
    if (timer) { clearTimeout(timer); timer = null; }
    return Promise.race([drain, deadline]);
  }

  window.PossimEvents = Object.freeze({
    // providers: enabled(), operatorId(), register(), returnId(), send(events) -> Promise, log(message)
    configure(providers) {
      ctx = Object.assign({}, ctx, providers || {});
      if (!hooked && window.PosEvents && window.PosEvents.onRecord) { hooked = true; window.PosEvents.onRecord(capture); }
    },
    flush, flushNow,
    // Hold sending while the session may belong to someone else (a manager decision), then resume.
    suspend() { suspended = true; },
    resume() { suspended = false; if (outbox.length) schedule(0); },
    toEnvelope: (ev, link) => toEnvelope(ev, link),
    catalogNames: () => Object.keys(CATALOG),
    status: () => ({ queued: outbox.length, sent: stats.sent, duplicates: stats.duplicates, rejected: stats.rejected, skipped: stats.skipped, skippedBy: Object.assign({}, stats.skippedBy), lastError: stats.lastError, suspended }),
    clearOutbox() { outbox = []; saveOutbox(); },
  });
})();
