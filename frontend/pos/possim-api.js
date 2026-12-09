/*
 * Connected provider: calls the PosSim backend (docs/api in the PosSim repository).
 * Used only when the register mode is "connected". Every call is asynchronous and resolves
 * with the PosSim JSON, or rejects with a PosSimError carrying the HTTP status, the error
 * code when PosSim sends one, and a message that can be shown to the cashier.
 *
 * The page must share an origin with PosSim (/api/v1/...): served by PosSim itself, or by
 * dev-server.js, which forwards /api/ to it. That keeps the session cookie and the CSRF
 * cookie readable, as the PosSim frontend contract requires.
 */
(function () {
  'use strict';

  const BASE = '/api/v1';
  let csrfFromHeader = null;

  class PosSimError extends Error {
    constructor(status, body, message) {
      super(message);
      this.name = 'PosSimError';
      this.status = status;
      this.body = body;
      this.code = (body && body.code) || null;
    }
  }

  const readCookie = name => {
    const match = document.cookie.match(new RegExp('(?:^|; )' + name + '=([^;]*)'));
    return match ? decodeURIComponent(match[1]) : null;
  };
  // HTTP Basic needs Latin-1 for btoa; encode the UTF-8 bytes first.
  const basicHeader = (username, password) => 'Basic ' + btoa(unescape(encodeURIComponent(username + ':' + password)));

  // The cookie is the current token. GET /auth/csrf sets it when it is missing.
  async function csrfToken(refresh) {
    if (!refresh) {
      const fromCookie = readCookie('XSRF-TOKEN') || csrfFromHeader;
      if (fromCookie) return fromCookie;
    }
    const res = await fetch(BASE + '/auth/csrf', { credentials: 'same-origin', cache: 'no-store' });
    csrfFromHeader = res.headers.get('X-XSRF-TOKEN') || csrfFromHeader;
    return readCookie('XSRF-TOKEN') || csrfFromHeader;
  }

  function describe(status, body) {
    if (body && body.message) return body.message;
    if (status === 0) return 'PosSim could not be reached. Check that the backend is running.';
    if (status === 401) return 'PosSim did not accept the sign-in. Sign on again.';
    if (status === 403) return 'PosSim refused this action for the signed-in employee.';
    if (status === 404) return 'PosSim could not find that record.';
    if (status === 501) return 'PosSim does not support this action yet.';
    if (status === 502) return 'PosSim is not reachable from the register server.';
    return 'PosSim answered with HTTP ' + status + '.';
  }

  async function request(method, path, options) {
    const opts = options || {};
    let url = BASE + path;
    if (opts.query) {
      const q = new URLSearchParams();
      Object.keys(opts.query).forEach(key => {
        const value = opts.query[key];
        if (value !== undefined && value !== null && value !== '') q.set(key, value);
      });
      const qs = q.toString();
      if (qs) url += '?' + qs;
    }
    const send = async refreshCsrf => {
      const headers = { Accept: 'application/json' };
      if (opts.body !== undefined) headers['Content-Type'] = 'application/json';
      if (method !== 'GET') headers['X-XSRF-TOKEN'] = await csrfToken(refreshCsrf);
      if (opts.basic) headers.Authorization = basicHeader(opts.basic.username, opts.basic.password);
      return fetch(url, {
        method,
        headers,
        credentials: 'same-origin',
        cache: 'no-store',
        body: opts.body === undefined ? undefined : JSON.stringify(opts.body),
      });
    };
    let res;
    try {
      res = await send(false);
      // A stale CSRF token is a 403 (signed in) or an empty 401 (anonymous). Fetch a fresh one once.
      if (method !== 'GET' && (res.status === 403 || (res.status === 401 && !opts.basic))) {
        const retry = await send(true);
        res = retry;
      }
    } catch (err) {
      throw new PosSimError(0, null, describe(0, null));
    }
    const header = res.headers.get('X-XSRF-TOKEN');
    if (header) csrfFromHeader = header;
    const text = await res.text();
    let data = null;
    if (text) {
      try { data = JSON.parse(text); } catch (err) { data = { message: text.slice(0, 300) }; }
    }
    if (!res.ok) throw new PosSimError(res.status, data, describe(res.status, data));
    return data;
  }

  const id = value => encodeURIComponent(String(value));

  window.PosSimApi = Object.freeze({
    PosSimError,

    // Authentication (docs/api/authentication.md).
    login: (username, password) => request('POST', '/auth/login', { body: { username, password } }),
    logout: () => request('POST', '/auth/logout'),
    me: () => request('GET', '/auth/me'),

    // Customers (docs/api/customers.md). Search needs a non-blank query; pages hold at most 50.
    searchCustomers: query => request('GET', '/customers', { query: { query, size: 50 } }).then(page => page.items || []),
    customerPurchases: customerId => request('GET', '/customers/' + id(customerId) + '/purchases', { query: { size: 50 } }).then(page => page.items || []),

    // Sale lookup (docs/api/transactions.md). No match is a 404, returned here as an empty list.
    findSales: receiptNumber => request('GET', '/transactions', { query: { receiptNumber } })
      .catch(err => { if (err.status === 404) return []; throw err; }),
    getSale: saleId => request('GET', '/transactions/' + id(saleId)),

    // Return lifecycle (docs/api/returns.md). The client never sends a price or a total.
    createReturn: saleId => request('POST', '/returns', { body: { originalTransactionId: saleId } }),
    createBlindReturn: (customerId, storeId, registerId) => request('POST', '/returns', {
      body: { returnBasis: 'BLIND', customerId, storeId, registerId },
    }),
    associateCustomer: (returnId, customerId) => request('PATCH', '/returns/' + id(returnId), {
      body: { returningCustomerId: customerId == null ? null : customerId },
    }),
    getReturn: returnId => request('GET', '/returns/' + id(returnId)),
    addItem: (returnId, item) => {
      const body = { quantity: item.quantity, reasonCode: item.reasonCode, condition: item.condition };
      if (item.sku) body.sku = item.sku;
      else body.originalSaleLineId = item.originalSaleLineId;
      return request('POST', '/returns/' + id(returnId) + '/items', { body });
    },
    updateItem: (returnId, itemId, change) => request('PATCH', '/returns/' + id(returnId) + '/items/' + id(itemId), { body: change }),
    deleteItem: (returnId, itemId) => request('DELETE', '/returns/' + id(returnId) + '/items/' + id(itemId)),
    selectTender: (returnId, tenderType) => request('PUT', '/returns/' + id(returnId) + '/tender', { body: { tenderType } }),
    complete: returnId => request('POST', '/returns/' + id(returnId) + '/complete'),

    // Activity log (docs/api/pos-events.md): 1 to 100 catalog events. Evidence only, never scoring.
    postEvents: events => request('POST', '/pos-events', { body: { events } }),

    // Manager review (docs/api/manager-review.md). Sent with the manager's own credentials as
    // HTTP Basic, so the decision is recorded under the manager and not the signed-in cashier.
    managerDecision: (returnId, decision, note, manager) => request('POST', '/returns/' + id(returnId) + '/manager-decisions', {
      body: { decision, note: note || null },
      basic: manager,
    }),
  });
})();
