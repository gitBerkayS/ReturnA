/*
 * Development server for the register. It serves this folder and forwards /api/ to PosSim,
 * so the page and the API share one origin. PosSim's session cookie and CSRF cookie then
 * work as its frontend contract expects, with no CORS setting on the backend.
 *
 *   node dev-server.js                     register on http://localhost:5510, PosSim on :8080
 *   PORT=5600 POSSIM_URL=http://host:8080 node dev-server.js
 *
 * It removes WWW-Authenticate from PosSim's 401 answers. Without that the browser opens its
 * own sign-in dialog whenever a password is wrong.
 */
'use strict';

const http = require('http');
const fs = require('fs');
const path = require('path');

const PORT = Number(process.env.PORT) || 5510;
const BACKEND = new URL(process.env.POSSIM_URL || 'http://localhost:8080');
const ROOT = __dirname;
const TYPES = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.md': 'text/markdown; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.png': 'image/png',
};

function serveFile(req, res) {
  let name;
  try {
    name = decodeURIComponent(new URL(req.url, 'http://register').pathname);
  } catch (err) {
    res.writeHead(400);
    return res.end('Bad path');
  }
  if (name === '/') name = '/Mock Returns.html';
  const file = path.join(ROOT, path.normalize(name));
  if (!file.startsWith(ROOT + path.sep) || path.basename(file) === 'dev-server.js') {
    res.writeHead(404);
    return res.end('Not found');
  }
  fs.readFile(file, (err, body) => {
    if (err) {
      res.writeHead(404);
      return res.end('Not found');
    }
    res.writeHead(200, { 'Content-Type': TYPES[path.extname(file).toLowerCase()] || 'application/octet-stream', 'Cache-Control': 'no-store' });
    res.end(body);
  });
}

function forward(req, res) {
  const headers = Object.assign({}, req.headers, { host: BACKEND.host });
  // Present the call to PosSim as same-origin, which is what the page is from its point of view.
  delete headers.origin;
  delete headers.referer;
  const upstream = http.request({
    protocol: BACKEND.protocol,
    hostname: BACKEND.hostname,
    port: BACKEND.port || 80,
    path: req.url,
    method: req.method,
    headers,
  }, answer => {
    const out = Object.assign({}, answer.headers);
    delete out['www-authenticate'];
    res.writeHead(answer.statusCode, out);
    answer.pipe(res);
  });
  upstream.on('error', () => {
    if (res.headersSent) return res.end();
    res.writeHead(502, { 'Content-Type': 'application/json' });
    res.end(JSON.stringify({ status: 502, message: 'PosSim is not reachable at ' + BACKEND.origin + '. Start the backend and try again.' }));
  });
  req.pipe(upstream);
}

http.createServer((req, res) => (req.url.startsWith('/api/') ? forward(req, res) : serveFile(req, res)))
  .listen(PORT, '127.0.0.1', () => {
    console.log('Register: http://localhost:' + PORT + '/');
    console.log('Forwarding /api/ to ' + BACKEND.origin);
  });
