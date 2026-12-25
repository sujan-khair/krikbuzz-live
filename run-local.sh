#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/backend"
echo "Starting Krikbuzz Live (Spring Boot + H2 + Live Demo Simulator) on http://localhost:8080 ..."
exec mvn spring-boot:run
