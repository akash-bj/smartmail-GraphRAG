#!/usr/bin/env bash
set -uo pipefail

ROOT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
PYTHON_ENV="$ROOT_DIR/agent-service/.venv"
PYTHON="$PYTHON_ENV/bin/python"

for command in java node npm python3; do
  if ! command -v "$command" >/dev/null 2>&1; then
    printf 'Missing required command: %s\n' "$command" >&2
    exit 1
  fi
done

if [[ ! -x "$ROOT_DIR/mvnw" ]]; then
  printf 'Maven wrapper is missing or not executable: %s/mvnw\n' "$ROOT_DIR" >&2
  exit 1
fi

if [[ ! -x "$ROOT_DIR/frontend/node_modules/.bin/vite" ]]; then
  printf 'Installing frontend dependencies...\n'
  npm --prefix "$ROOT_DIR/frontend" ci || exit $?
fi

if [[ ! -x "$PYTHON" ]] || ! "$PYTHON" -c 'import fastapi, uvicorn, crewai, neo4j' >/dev/null 2>&1; then
  printf 'Setting up Python agent-service dependencies...\n'
  python3 -m venv "$PYTHON_ENV" || exit $?
  "$PYTHON" -m pip install -r "$ROOT_DIR/agent-service/requirements.txt" || exit $?
fi

services=()
cleanup() {
  trap - EXIT INT TERM
  for pid in "${services[@]}"; do
    kill "$pid" 2>/dev/null || true
  done
  for pid in "${services[@]}"; do
    wait "$pid" 2>/dev/null || true
  done
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

printf 'Starting Python agent service on http://127.0.0.1:8001\n'
(cd "$ROOT_DIR/agent-service" && exec "$PYTHON" -m uvicorn main:app --host 127.0.0.1 --port 8001) &
services+=("$!")

printf 'Starting Spring Boot on http://localhost:8081\n'
(cd "$ROOT_DIR" && SPRING_CONFIG_IMPORT='optional:file:.env[.properties]' ./mvnw spring-boot:run) &
services+=("$!")

printf 'Starting frontend on http://localhost:5173\n'
(cd "$ROOT_DIR/frontend" && exec npm run dev -- --host 127.0.0.1) &
services+=("$!")

printf '\nAll services are running. Press Ctrl+C to stop them.\n'
printf 'MySQL must already be running. Neo4j is optional unless graph features are enabled.\n'
if wait -n "${services[@]}"; then
  status=0
else
  status=$?
fi
printf '\nA service stopped; shutting down the others.\n'
exit "$status"
