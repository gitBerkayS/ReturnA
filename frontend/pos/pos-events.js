/*
 * Durable, structured event history for the Fake POS prototype.
 * This is local-only until a POS simulator event-ingestion API is connected.
 */
(function () {
  'use strict';

  const STORAGE_KEY = 'fake-pos.structured-events.v1';
  const events = [];
  const listeners = [];
  const recordListeners = [];
  let nextSequence = 1;
  let activeSession = null;
  let screenProvider = () => null;
  let transactionProvider = () => null;
  let actorProvider = () => ({ id: null, role: 'cashier', identitySource: 'demo-placeholder-not-authenticated' });
  let storageError = '';
  // The current event batch. Counting starts when the page loads (boot) and the batch is
  // handed over (takeBatch) when the cashier confirms the tender amount, then starts again at 0.
  let batch = null;
  let lastSentBatch = null;

  function makeId(prefix) {
    if (window.crypto && typeof window.crypto.randomUUID === 'function') return prefix + '-' + window.crypto.randomUUID();
    return prefix + '-' + Date.now().toString(36) + '-' + Math.random().toString(36).slice(2, 12);
  }

  function load() {
    try {
      const raw = window.localStorage.getItem(STORAGE_KEY);
      if (!raw) return;
      const saved = JSON.parse(raw);
      if (!Array.isArray(saved)) return;
      saved.forEach(item => {
        if (item && typeof item === 'object' && typeof item.eventId === 'string' && typeof item.type === 'string') {
          events.push(item);
          if (Number.isInteger(item.sequence) && item.sequence >= nextSequence) nextSequence = item.sequence + 1;
        }
      });
      const starts = events.filter(item => item.type === 'return_started');
      const lastStart = starts[starts.length - 1];
      if (lastStart && lastStart.returnSessionId && !events.some(item => item.type === 'return_session_ended' && item.returnSessionId === lastStart.returnSessionId)) {
        activeSession = {
          id: lastStart.returnSessionId,
          transactionId: lastStart.transactionId,
          startedAt: lastStart.occurredAt,
          endedAt: null,
          status: 'in_progress',
          returnPath: lastStart.details && lastStart.details.returnPath,
        };
        finishReturnSession('interrupted', 'previous_page_ended_without_close');
      }
    } catch (error) {
      storageError = error instanceof Error ? error.message : 'Saved event history could not be loaded.';
    }
  }

  function persist() {
    try {
      window.localStorage.setItem(STORAGE_KEY, JSON.stringify(events));
      storageError = '';
      return true;
    } catch (error) {
      storageError = error instanceof Error ? error.message : 'Event history could not be saved locally.';
      return false;
    }
  }

  function emit() {
    listeners.slice().forEach(listener => {
      try { listener(); } catch (_) { /* A display listener must not interrupt event capture. */ }
    });
  }

  function sessionSequence(sessionId) {
    if (!sessionId) return null;
    let count = 0;
    for (let i = 0; i < events.length; i += 1) if (events[i].returnSessionId === sessionId) count += 1;
    return count + 1;
  }

  function record(type, details, options) {
    const opts = options || {};
    const event = {
      eventId: makeId('EVT'),
      type: String(type || 'pos.action'),
      occurredAt: new Date().toISOString(),
      sequence: nextSequence++,
      returnSessionId: opts.returnSessionId || (activeSession && !activeSession.endedAt && activeSession.id) || null,
      returnSequence: sessionSequence(opts.returnSessionId || (activeSession && !activeSession.endedAt && activeSession.id) || null),
      transactionId: opts.transactionId !== undefined ? opts.transactionId : transactionProvider(),
      actor: actorProvider(),
      screen: opts.screen !== undefined ? opts.screen : screenProvider(),
      source: 'fake-pos',
      details: details && typeof details === 'object' ? details : {},
      batchId: batch ? batch.id : null,
      batchSequence: batch ? batch.events.length + 1 : null,
      persisted: false,
    };
    events.push(event);
    if (batch) batch.events.push(event);
    event.persisted = persist();
    recordListeners.slice().forEach(listener => {
      try { listener(event); } catch (_) { /* A forwarder must not interrupt event capture. */ }
    });
    emit();
    return event;
  }

  function beginReturnSession(transactionId, returnPath) {
    if (activeSession && !activeSession.endedAt) {
      record('return_session_interrupted', { reason: 'A new return was started before the previous return session was closed.' }, { returnSessionId: activeSession.id, transactionId: activeSession.transactionId });
      activeSession.endedAt = new Date().toISOString();
      activeSession.status = 'interrupted';
    }
    activeSession = {
      id: makeId('RET'),
      transactionId: transactionId,
      startedAt: new Date().toISOString(),
      endedAt: null,
      status: 'in_progress',
      returnPath: returnPath || null,
    };
    record('return_started', { returnPath: activeSession.returnPath }, { returnSessionId: activeSession.id, transactionId: transactionId });
    return activeSession.id;
  }

  function finishReturnSession(status, reason) {
    if (!activeSession || activeSession.endedAt) return;
    record('return_session_ended', { status: status, reason: reason || null }, { returnSessionId: activeSession.id, transactionId: activeSession.transactionId });
    activeSession.endedAt = new Date().toISOString();
    activeSession.status = status;
    persist();
    emit();
  }

  // Start a new batch. reason is 'page_load' on boot or 'simulation_restarted'.
  function startBatch(reason) {
    batch = { id: makeId('BATCH'), startedAt: new Date().toISOString(), startReason: reason || 'page_load', events: [] };
    record('register_booted', { reason: batch.startReason });
    emit();
    return batch.id;
  }

  // Hand over every event since boot or since the last hand-over, and start counting again at 0.
  function takeBatch(closeReason) {
    const sent = {
      batchId: batch.id,
      startedAt: batch.startedAt,
      closedAt: new Date().toISOString(),
      startReason: batch.startReason,
      closeReason: closeReason || 'tender_amount_confirmed',
      eventCount: batch.events.length,
      events: batch.events.slice(),
    };
    lastSentBatch = { batchId: sent.batchId, eventCount: sent.eventCount, closedAt: sent.closedAt };
    batch = { id: makeId('BATCH'), startedAt: sent.closedAt, startReason: 'previous_batch_sent', events: [] };
    emit();
    return sent;
  }

  function setContext(providers) {
    const p = providers || {};
    if (typeof p.screen === 'function') screenProvider = p.screen;
    if (typeof p.transactionId === 'function') transactionProvider = p.transactionId;
    if (typeof p.actor === 'function') actorProvider = p.actor;
  }

  function eventsForSession(sessionId) {
    return events.filter(item => item.returnSessionId === sessionId);
  }

  function download() {
    record('event_history_exported', { exportedEventCount: events.length + 1 });
    const payload = {
      schemaVersion: 1,
      exportedAt: new Date().toISOString(),
      source: 'Fake POS local event history',
      liveBackendConnected: false,
      events: events,
    };
    const url = URL.createObjectURL(new Blob([JSON.stringify(payload, null, 2)], { type: 'application/json' }));
    const link = document.createElement('a');
    link.href = url;
    link.download = 'fake-pos-event-history.json';
    link.click();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  }

  function controlDetails(target) {
    const el = target && target.closest ? target.closest('button,[role="button"],input,textarea,select,[data-sel],[data-pk],[data-ri],[data-ti],[data-ci],[data-fill],[data-rfill],[data-associate]') : null;
    if (!el) return null;
    const mayUseText = el.tagName === 'BUTTON' || ['data-ri', 'data-ti', 'data-ci'].some(attr => el.hasAttribute(attr));
    const label = (el.getAttribute('aria-label') || el.getAttribute('title') || (mayUseText ? el.textContent : '') || '').trim().replace(/\s+/g, ' ').slice(0, 80);
    let controlId = el.id || null;
    if (!controlId && el.hasAttribute('data-sel')) controlId = 'customer-result-row';
    if (!controlId && el.hasAttribute('data-kid')) controlId = 'function-key';
    if (!controlId && el.hasAttribute('data-pk')) controlId = 'receipt-line';
    if (!controlId && el.hasAttribute('data-ri')) controlId = 'reason-option';
    if (!controlId && el.hasAttribute('data-ti')) controlId = 'tender-option';
    if (!controlId && el.hasAttribute('data-ci')) controlId = 'country-option';
    if (!controlId && el.hasAttribute('data-fill')) controlId = 'sample-item-shortcut';
    if (!controlId && el.hasAttribute('data-rfill')) controlId = 'sample-receipt-shortcut';
    if (!controlId && el.hasAttribute('data-associate')) controlId = 'commissioned-associate-row';
    return { controlId: controlId || el.tagName.toLowerCase(), label: label || null };
  }

  function installInteractionCapture(rootId) {
    const root = document.getElementById(rootId || 'regwrap');
    if (!root || root.dataset.eventCaptureInstalled === 'true') return;
    root.dataset.eventCaptureInstalled = 'true';
    const lastValues = new WeakMap();
    const beforeValues = new WeakMap();

    root.addEventListener('click', event => {
      const target = event.target;
      const control = controlDetails(target);
      if (!control) return;
      const pointerType = event.pointerType || (event.detail === 0 ? 'keyboard' : 'pointer');
      record('ui_control_activated', { control: control, inputMethod: pointerType, screen: screenProvider() });
    }, true);

    root.addEventListener('focusin', event => {
      const el = event.target;
      if (!el || !('value' in el)) return;
      lastValues.set(el, String(el.value || ''));
    }, true);

    root.addEventListener('beforeinput', event => {
      const el = event.target;
      if (el && 'value' in el) beforeValues.set(el, String(el.value || ''));
    }, true);

    root.addEventListener('input', event => {
      const el = event.target;
      if (!el || !('value' in el)) return;
      const id = el.id || el.name || el.tagName.toLowerCase();
      const oldValue = beforeValues.has(el) ? beforeValues.get(el) : (lastValues.has(el) ? lastValues.get(el) : '');
      const newValue = String(el.value || '');
      const password = /password/i.test(id);
      const secret = /pin|password|card/i.test(id);
      const personal = /^f_|comment/i.test(id) || /serial|ticket|barcode/i.test(id);
      const numericBusinessValue = /^rq_\d+$/.test(id) || ['ovIn', 'cashIn'].includes(id);
      const details = {
        field: id,
        editNumberForField: (Number(el.dataset.eventEditCount) || 0) + 1,
        inputType: event.inputType || null,
        valueRedacted: secret || personal || !numericBusinessValue,
      };
      el.dataset.eventEditCount = String(details.editNumberForField);
      if (password) {
        // Passwords are never recorded, including their lengths.
      } else if (numericBusinessValue && !secret) {
        details.before = oldValue;
        details.after = newValue;
      } else {
        details.beforeLength = oldValue.length;
        details.afterLength = newValue.length;
      }
      record('field_edited', details);
      lastValues.set(el, newValue);
      beforeValues.delete(el);
    }, true);

    root.addEventListener('change', event => {
      const el = event.target;
      if (!el || el.tagName !== 'SELECT') return;
      const id = el.id || el.name || 'select';
      const previous = lastValues.has(el) ? lastValues.get(el) : null;
      const current = String(el.value || '');
      const privateValue = /^f_|comment|pin|password|card|serial|ticket|barcode/i.test(id);
      record('selection_changed', {
        field: id,
        before: privateValue ? null : previous,
        after: privateValue ? null : current,
        valueRedacted: privateValue,
        editNumberForField: (Number(el.dataset.eventEditCount) || 0) + 1,
      });
      el.dataset.eventEditCount = String((Number(el.dataset.eventEditCount) || 0) + 1);
      lastValues.set(el, current);
    }, true);
  }

  load();
  startBatch('page_load');

  window.addEventListener('pagehide', () => {
    if (activeSession && !activeSession.endedAt) {
      finishReturnSession('interrupted', 'page_closed_or_reloaded');
    }
  });

  window.PosEvents = Object.freeze({
    record: record,
    beginReturnSession: beginReturnSession,
    finishReturnSession: finishReturnSession,
    setContext: setContext,
    getAll: () => events.slice(),
    getBatch: () => (batch ? batch.events.slice() : []),
    getLastSentBatch: () => (lastSentBatch ? Object.assign({}, lastSentBatch) : null),
    startBatch: startBatch,
    takeBatch: takeBatch,
    getForSession: eventsForSession,
    getActiveSession: () => activeSession && !activeSession.endedAt ? Object.assign({}, activeSession) : null,
    getStorageError: () => storageError,
    subscribe: listener => { listeners.push(listener); return () => { const i = listeners.indexOf(listener); if (i >= 0) listeners.splice(i, 1); }; },
    // Called with each new event right after it is stored (used by possim-events.js).
    onRecord: listener => { recordListeners.push(listener); },
    download: download,
    installInteractionCapture: installInteractionCapture,
  });
})();
