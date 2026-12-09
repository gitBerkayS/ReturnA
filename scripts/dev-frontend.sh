#!/usr/bin/env bash
# Start the register on http://localhost:5510 and proxy /api/ to PosSim.
# Optional: PORT=5600 POSSIM_URL=http://127.0.0.1:8080 ./scripts/dev-frontend.sh
set -euo pipefail
cd "$(dirname "$0")/../frontend/pos"
exec node dev-server.js
