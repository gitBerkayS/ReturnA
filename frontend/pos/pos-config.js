/*
 * Register mode. "demo" runs every feature against the local fixtures. "connected" is the
 * setup for the PosSim backend: features PosSim does not support stay in the code but are
 * switched off, so the register only offers what the backend can record.
 * The mode is kept in this browser and can be forced with ?mode=demo or ?mode=connected.
 */
(function () {
  'use strict';

  const STORAGE_KEY = 'fake-pos.mode.v1';
  const MODES = ['demo', 'connected'];

  // Features PosSim does not support. Each is off in connected mode and on in demo mode.
  const FEATURES = {
    tillOperations: 'Register Options and Manage Tills (post void, no sale, paid out, deposit, reconcile)',
    trainingMode: 'Training mode',
    priceOverride: 'Price Override and Change Price on return lines',
    returnDiscount: 'Discounts on return lines',
    cardSerialLookup: 'Receipt lookup by card or serial number',
    createCustomer: 'Creating a customer',
    cancelAfterDrawer: 'Cancelling a return after the drawer opens',
    multiReceipt: 'Returning from more than one receipt in a transaction',
    // Connected mode stays off until the blind-return backend WIP is committed with this client.
    blindReturn: 'Blind returns (no-receipt SKU returns)',
  };

  function readMode() {
    try {
      const forced = new URLSearchParams(window.location.search).get('mode');
      if (MODES.includes(forced)) return forced;
      const saved = window.localStorage.getItem(STORAGE_KEY);
      if (MODES.includes(saved)) return saved;
    } catch (_) { /* Storage or URL access can fail on some local pages; fall back to demo. */ }
    return 'demo';
  }

  let mode = readMode();

  window.PosConfig = Object.freeze({
    getMode: () => mode,
    isConnected: () => mode === 'connected',
    setMode(next) {
      if (!MODES.includes(next)) return mode;
      mode = next;
      try { window.localStorage.setItem(STORAGE_KEY, mode); } catch (_) { /* The mode still applies to this page. */ }
      return mode;
    },
    // Whether a feature can be used in the current mode. Unknown feature names are allowed.
    allows: feature => mode !== 'connected' || !Object.prototype.hasOwnProperty.call(FEATURES, feature),
    label: feature => FEATURES[feature] || feature,
    features: () => Object.assign({}, FEATURES),
  });
})();
