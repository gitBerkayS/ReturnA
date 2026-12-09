#!/usr/bin/env bash
# Start PosSim on http://localhost:8080 (default dev profile).
set -euo pipefail
cd "$(dirname "$0")/.."
exec ./mvnw spring-boot:run
