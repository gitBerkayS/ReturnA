#!/usr/bin/env bash
# Optional Returna scoring agent on http://localhost:8081.
# Set RETURNA_SHAREDSECRET to the same value used by PosSim when
# possim.tender.authorization-route=returna. Do not commit secrets.
set -euo pipefail
cd "$(dirname "$0")/.."
if [[ -z "${RETURNA_SHAREDSECRET:-}" ]]; then
  echo "Set RETURNA_SHAREDSECRET before starting the agent." >&2
  exit 1
fi
exec ./mvnw -f returna-agent/pom.xml spring-boot:run
