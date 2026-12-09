/*
 * The current provider reads the local demo fixtures. A future provider can
 * replace these methods with calls to the RETURNA/POS backend API while the
 * register screens continue to use the same operations.
 */
(function () {
  'use strict';

  const data = window.PosDemoData;
  // Normalize card digits and receipt identifiers for sample lookups.
  const digits = value => String(value || '').replace(/\D/g, '');
  const normTx = value => String(value || '').toUpperCase().replace(/[^A-Z0-9]/g, '');
  // Match the date format and day-offset calculation used on the register screens.
  const normDate = value => {
    const parts = String(value || '').split(/\D+/).filter(Boolean);
    return parts.length === 3 ? parts[0].padStart(2, '0') + '/' + parts[1].padStart(2, '0') + '/' + parts[2] : '';
  };
  const saleDate = sale => new Date(Date.now() - sale.daysAgo * 864e5)
    .toLocaleDateString('en-US', { month: '2-digit', day: '2-digit', year: 'numeric' });

  // Stand-in policy values and in-memory ledgers. The backend replaces all of these.
  const POLICY = { managerApprovalThreshold: 200, openingFloat: 150 };
  const PAID_OUT_LIMITS = { PO1: 25, PO2: 15, PO3: 40 };
  const TENDER_GROUPS = { 'Cash': 'CASH', 'Card': 'CCARD', 'Original Card': 'CCARD', 'Store Credit': 'VOUCH' };
  const SPLIT_WINDOW_MS = 30 * 60 * 1000;
  const MARKDOWN_APPROVAL_RATIO = 0.75;
  let refunds = [];
  let demoRiskResult = 'low';
  let sentPayloads = [];
  let tillMoves = [];
  const today = () => new Date().toISOString().slice(0, 10);
  const r2 = n => Math.round((n + Number.EPSILON) * 100) / 100;

  // Keep the same field matching behavior as the original local customer search.
  window.PosApi = Object.freeze({
    searchCustomers(query, country) {
      const low = value => String(value || '').toLowerCase();
      return data.CUSTOMERS.filter(customer =>
        (customer.country || 'US') === country &&
        (!query.phone || customer.phone.replace(/\D/g, '').includes(query.phone.replace(/\D/g, ''))) &&
        (!query.last || low(customer.last).startsWith(low(query.last))) &&
        (!query.first || low(customer.first).startsWith(low(query.first))) &&
        (!query.city || low(customer.city).includes(low(query.city))) &&
        (!query.state || low(customer.state) === low(query.state)) &&
        (!query.postal || customer.postal.startsWith(query.postal)) &&
        (!query.custno || low(customer.id).includes(low(query.custno))) && !query.loyalty
      );
    },

    // Add a newly created demo profile to the in-memory customer catalogue.
    addCustomer(customer) {
      data.CUSTOMERS.push(customer);
      return customer;
    },

    // Find a sample item by the scanned or typed item number.
    getItem(itemNumber) {
      return data.ITEMS[itemNumber] || null;
    },

    // Match a receipt using the supported barcode, ticket, card, or serial criteria.
    searchSales(criteria) {
      const ticketFields = [criteria.ticket, criteria.date, criteria.store, criteria.reg];
      const cardDigits = digits(criteria.card);
      let method = '';
      let sales = [];

      if (criteria.barcode) {
        method = 'transaction barcode ' + criteria.barcode;
        sales = data.getSales().filter(sale => normTx(sale.barcode) === normTx(criteria.barcode));
      } else if (ticketFields.every(Boolean)) {
        method = 'ticket ' + criteria.ticket + ', ' + criteria.date + ', store ' + criteria.store + ', register ' + criteria.reg;
        sales = data.getSales().filter(sale =>
          sale.no === criteria.ticket.replace(/\D/g, '') &&
          saleDate(sale) === normDate(criteria.date) &&
          sale.store === criteria.store.replace(/\D/g, '') &&
          sale.reg === criteria.reg.replace(/\D/g, '')
        );
      } else if (ticketFields.some(Boolean)) {
        return { error: 'partial-ticket' };
      } else if (criteria.card) {
        if (cardDigits.length < 4) return { error: 'invalid-card' };
        method = 'card ending ' + cardDigits.slice(-4);
        sales = data.getSales().filter(sale => sale.cardLast && cardDigits.endsWith(sale.cardLast));
      } else if (criteria.serial) {
        method = 'serial ' + criteria.serial;
        sales = data.getSales().filter(sale => sale.lines.some(line =>
          line.serial && line.serial.toUpperCase() === criteria.serial.toUpperCase()
        ));
      } else {
        return { error: 'missing-criteria' };
      }

      sales.sort((left, right) => left.daysAgo - right.daysAgo);
      return { method, sales };
    },

    // List a customer's receipts in newest-first order for the lookup shortcuts.
    listSalesForCustomer(customerId) {
      return data.getSales().filter(sale => customerId && sale.cust === customerId)
        .sort((left, right) => left.daysAgo - right.daysAgo);
    },

    // Resolve a receipt identifier for detail views and sample-data updates.
    findSaleByNumber(receiptNumber) {
      return data.getSales().find(sale => sale.no === receiptNumber) || null;
    },

    // Reflect a completed receipt return in the mutable sample receipt.
    recordReturnedLine(receiptNumber, lineIndex, quantity) {
      const sale = this.findSaleByNumber(receiptNumber);
      if (sale && sale.lines[lineIndex]) sale.lines[lineIndex].returned += quantity;
    },

    // STUB: map a POS tender name to its ReSA tender group (CASH, CCARD, CHECK, VOUCH).
    getTenderGroup(tenderName) {
      return TENDER_GROUPS[tenderName] || 'UNKNOWN';
    },

    // STUB: the refund amount above which a return needs a manager. Backend policy later.
    getReturnPolicy() {
      return Object.assign({}, POLICY);
    },

    // STUB: look for same-day refunds to one customer that each stay under the threshold
    // but add up to more than it. Returns null when there is nothing to check.
    checkSplitReturn(request) {
      // Same customer, same item, same store, within 30 minutes (both ends included).
      if (!request.customerId || !(request.refundAmount > 0)) return null;
      const threshold = POLICY.managerApprovalThreshold;
      const now = request.at || Date.now();
      const earlier = refunds.filter(r => r.customerId === request.customerId && r.itemId === request.itemId && r.storeId === request.storeId &&
        now - r.at <= SPLIT_WINDOW_MS && r.amount > 0 && r.amount < threshold && r.transactionId !== request.transactionId);
      const related = [...new Set(earlier.map(r => r.transactionId))];
      const combined = r2(earlier.reduce((a, r) => a + r.amount, 0) + request.refundAmount);
      return {
        managerApprovalThreshold: threshold,
        underThreshold: request.refundAmount < threshold,
        relatedTransactionIds: related,
        splitIndex: related.length + 1,
        combinedRefundAmount: combined,
        splitWindowMinutes: SPLIT_WINDOW_MS / 60000,
        flagged: request.refundAmount < threshold && related.length > 0 && combined >= threshold,
      };
    },

    // STUB: remember a completed refund so later split checks can see it.
    recordRefund(refund) {
      refunds.push({ customerId: refund.customerId, itemId: refund.itemId, storeId: refund.storeId, transactionId: refund.transactionId, amount: refund.amount, at: refund.at || Date.now() });
    },

    // STUB: forget a refund that was post voided.
    removeRefund(transactionId) {
      refunds = refunds.filter(r => r.transactionId !== transactionId);
    },

    // STUB: send one JSON file to RETURNA and wait for the risk result. The file has two
    // sections, "transaction" (the transaction details) and "events" (every event since the last send).
    // The real version posts it to the backend and resolves with its answer. It never times out:
    // the register keeps waiting. The demo answers after about two seconds with the demo switch value,
    // and while the switch says 'none' it keeps waiting until the switch changes.
    submitReturnForAssessment(payload) {
      sentPayloads.push({ sentAt: new Date().toISOString(), payload });
      return new Promise(resolve => {
        const answer = () => {
          if (demoRiskResult === 'none') return setTimeout(answer, 500);
          const high = demoRiskResult === 'high';
          resolve({ assessmentId: 'ASM-' + Date.now().toString(36), riskLevel: high ? 'high' : 'low', riskScore: high ? 82 : 14, reasons: high ? ['demo_switch_set_to_high'] : [] });
        };
        setTimeout(answer, 2000);
      });
    },

    // STUB: send the same JSON file for a sale-only transaction. Nothing is evaluated.
    sendTransactionPayload(payload) {
      sentPayloads.push({ sentAt: new Date().toISOString(), payload });
      return Promise.resolve({ accepted: true });
    },

    // Demo only: choose what the stand-in RETURNA answers ('low', 'high' or 'none').
    setDemoRiskResult(value) {
      demoRiskResult = ['low', 'high', 'none'].includes(value) ? value : 'low';
    },

    // Demo only: everything the stand-in has been sent, for checking the payloads.
    getSentPayloads() {
      return sentPayloads.slice();
    },

    // STUB: a price more than 25% below the bought price (under 75% of it) needs a manager.
    needsMarkdownApproval(boughtAmount, newAmount) {
      return boughtAmount > 0 && newAmount < r2(boughtAmount * MARKDOWN_APPROVAL_RATIO);
    },

    // STUB: check a manager's ID and password. The backend login API replaces this.
    verifyManager(employeeId, password) {
      const emp = data.EMPLOYEES.find(e => e.id === employeeId);
      if (!emp) return { ok: false, reason: 'unknown_employee' };
      if (emp.password !== password) return { ok: false, reason: 'invalid_password' };
      if (emp.role !== 'manager') return { ok: false, reason: 'not_a_manager' };
      return { ok: true, employee: { id: emp.id, name: emp.name } };
    },

    // STUB: the amount a paid-out reason is pre-authorized for.
    getPaidOutAuthorizedAmount(reasonCode) {
      return PAID_OUT_LIMITS[reasonCode] || 0;
    },

    // STUB: track cash moving in and out of the till (sales, refunds, paid outs, drops).
    recordTillMovement(kind, amount, transactionId) {
      tillMoves.push({ kind, amount: r2(amount), transactionId });
    },

    // STUB: the cash the system expects in the till: opening float plus all movements.
    getExpectedTillCash() {
      return r2(POLICY.openingFloat + tillMoves.reduce((a, m) => a + m.amount, 0));
    },

    // STUB: whether a store hour falls in a busy period (used by training_mode_enter).
    isPeakHour(hour) {
      return (hour >= 11 && hour < 14) || (hour >= 17 && hour < 20);
    },

    // Restore the sample receipts when the user restarts the simulation.
    reset() {
      refunds = [];
      tillMoves = [];
      return data.resetSales();
    },
  });
})();
