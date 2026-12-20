#!/usr/bin/env bash
# Starts PostgreSQL and Zipkin, then books, payments, orders and auth, with all logs in this terminal.
# Each log line is prefixed with the service name. Press Ctrl+C to stop everything.
set -euo pipefail
cd "$(dirname "$0")"
# Dev-only default. Set JWT_SECRET (at least 32 bytes) to override.
export JWT_SECRET="${JWT_SECRET:-dev-only-secret-change-me-0123456789abcdef}"

# Dev-only default for the orders service credential. Set SERVICE_CLIENT_SECRET (at least 32 bytes) to override.
export SERVICE_CLIENT_SECRET="${SERVICE_CLIENT_SECRET:-dev-only-orders-client-secret-0123456789}"
docker compose up -d --wait
mvn -q package -DskipTests

pids=()
stop() {
  trap - INT TERM EXIT
  echo "Stopping services..."
  # Kill each service's process group (mvn and the forked app).
  for pid in "${pids[@]:-}"; do
    [ -n "$pid" ] && kill -- -"$pid" 2>/dev/null || true
  done
  wait 2>/dev/null || true
}
trap stop INT TERM EXIT

start() {
  local name=$1 color=$2
  # setsid gives the service its own process group so stop() can kill all of it.
  setsid mvn -pl "$name" spring-boot:run > >(sed -u "s/^/\x1b[${color}m[$name]\x1b[0m /") 2>&1 &
  pids+=("$!")
}

start books 32
start payments 33
start orders 36
start auth 35

wait
