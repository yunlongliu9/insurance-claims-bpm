#!/usr/bin/env bash
# Insurance Claims BPM - local Minikube development environment
set -Eeuo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$ROOT"
NS=insurance
PROFILE=minikube
IMAGE=insurance-claims-bpm-app:latest
MOUNT=/mnt/insurance-app
LOG_DIR="$(mktemp -d "${TMPDIR:-/tmp}/insurance-k8s.XXXXXX")"
MOUNT_PID=""
PF_PIDS=()
MANAGE_APP=0

k() { kubectl --context="$PROFILE" -n "$NS" "$@"; }
m() { minikube -p "$PROFILE" "$@"; }
say() { printf '\n==> %s\n' "$*"; }
fail() { printf '\nERROR: %s\nLogs: %s\n' "$*" "$LOG_DIR" >&2; exit 1; }

stop_app() {
  k scale deployment/app --replicas=0 --request-timeout=15s >/dev/null || return 1
  local i pods
  for ((i=0;i<60;i++)); do
    pods="$(k get pods -l app=insurance-app -o name --request-timeout=10s)" || return 1
    [[ -z "$pods" ]] && return 0
    sleep 2
  done
  return 1
}

cleanup() {
  local rc=$? pid
  trap - EXIT INT TERM
  set +eu
  say 'Stopping port forwards and Quarkus...'
  if [[ ${#PF_PIDS[@]} -gt 0 ]]; then
    for pid in "${PF_PIDS[@]}"; do kill "$pid" 2>/dev/null; done
    for pid in "${PF_PIDS[@]}"; do wait "$pid" 2>/dev/null; done
  fi
  if [[ "$MANAGE_APP" == 1 ]]; then
    stop_app || echo 'WARNING: Quarkus did not stop cleanly; inspect kubectl get pods.' >&2
  fi
  if [[ -n "$MOUNT_PID" ]]; then
    kill -TERM "$MOUNT_PID" 2>/dev/null
    wait "$MOUNT_PID" 2>/dev/null
  fi
  printf '\nThe script does not stop Minikube, PostgreSQL, Artemis or CIB seven. PVCs and Secrets are preserved.\nLogs: %s\n' "$LOG_DIR"
  exit "$rc"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

for cmd in minikube kubectl docker curl lsof; do
  command -v "$cmd" >/dev/null || fail "Missing command: $cmd"
done
for f in pom.xml k8s/namespace.yaml k8s/postgres/statefulset.yaml k8s/artemis/statefulset.yaml k8s/cibseven/deployment.yaml k8s/app/deployment.yaml; do
  [[ -f "$f" ]] || fail "Missing file: $f (put this script at project root)"
done

say '1/7 Start Minikube and check infrastructure'
docker info >/dev/null 2>&1 || fail 'Start Docker Desktop first.'
m start
k wait --for=condition=Ready node/minikube --timeout=180s
kubectl --context="$PROFILE" -n kube-system rollout status deployment/coredns --timeout=180s
kubectl --context="$PROFILE" -n kube-system wait --for=condition=Ready pod/storage-provisioner --timeout=180s
k apply -f k8s/namespace.yaml

# Never recreate a password automatically: existing data may use it already.
for secret in postgres-secret artemis-secret; do
  key="$(k get secret "$secret" -o 'jsonpath={.data.password}')" || fail "Missing Secret: $secret"
  [[ -n "$key" ]] || fail "Secret $secret is missing key password"
  unset key
done

# Do not steal a port or mount from an already running session.
for port in 18080 18081 18161; do
  if lsof -nP -iTCP:"$port" -sTCP:LISTEN >/dev/null 2>&1; then
    fail "Local port $port already in use; close the old port-forward first."
  fi
done
if m ssh -- "mountpoint -q '$MOUNT'" >/dev/null 2>&1; then
  fail "An existing mount is active at $MOUNT. Close the old minikube mount terminal first."
fi

# Prevent Compose and Kubernetes dev instances from building the same source.
if [[ -n "$(docker ps -q --filter label=com.docker.compose.project=insurance-claims-bpm --filter label=com.docker.compose.service=app)" ]]; then
  fail 'The Compose app is running. Stop it with docker compose stop app first.'
fi

say '2/7 Stop any old Quarkus Pod and mount source code'
if k get deployment app >/dev/null 2>&1; then
  MANAGE_APP=1
  stop_app || fail 'Old app Pods did not stop.'
fi
minikube -p "$PROFILE" mount "$ROOT:$MOUNT" >"$LOG_DIR/mount.log" 2>&1 &
MOUNT_PID=$!
for ((i=0;i<60;i++)); do
  kill -0 "$MOUNT_PID" 2>/dev/null || fail 'minikube mount exited; inspect mount.log.'
  if m ssh -- "test -f '$MOUNT/pom.xml' && test -d '$MOUNT/src'" >/dev/null 2>&1; then break; fi
  sleep 2
done
[[ $i -lt 60 ]] || fail 'Source mount did not become available.'

say '3/7 Check local application image'
images="$(m image ls)"
if ! printf '%s\n' "$images" | grep -Eq '(^|/)insurance-claims-bpm-app:latest$'; then
  docker image inspect "$IMAGE" >/dev/null 2>&1 || fail "Missing Docker image: $IMAGE"
  m image load "$IMAGE"
fi

say '4/7 Start PostgreSQL and Artemis'
k apply -f k8s/postgres/
k rollout status sts/postgres --timeout=300s
for ((i=0;i<60;i++)); do
  if k exec postgres-0 -- pg_isready -U insurance -d insurance >/dev/null 2>&1; then break; fi
  sleep 2
done
[[ $i -lt 60 ]] || fail 'PostgreSQL is not accepting connections.'
k apply -f k8s/artemis/
k rollout status sts/artemis --timeout=300s

# Start a forwarding process and verify its actual HTTP response.
# Retrying the process handles a target that is not listening yet.
start_forward() {
  local service="$1" mapping="$2" url="$3" max="$4" pattern="${5:-}" pid="" body i
  for ((i=0;i<max;i++)); do
    kill -0 "$MOUNT_PID" 2>/dev/null || fail 'Source mount process exited.'
    if [[ -z "$pid" ]] || ! kill -0 "$pid" 2>/dev/null; then
      kubectl --context="$PROFILE" -n "$NS" port-forward --address 127.0.0.1 "svc/$service" "$mapping" >>"$LOG_DIR/$service-forward.log" 2>&1 &
      pid=$!
      PF_PIDS+=("$pid")
      sleep 1
    fi
    if body="$(curl -fsSL --max-time 3 "$url" 2>/dev/null)"; then
      if [[ -z "$pattern" || "$body" == *"$pattern"* ]]; then
        echo "Ready: $url"
        return 0
      fi
    fi
    sleep 2
  done
  fail "$service did not respond at $url; inspect $service-forward.log and kubectl logs."
}

# Check the Artemis console, then start the BPM engine.
start_forward artemis 18161:8161 http://127.0.0.1:18161/console/ 90
say '5/7 Start CIB seven'
k apply -f k8s/cibseven/
k rollout status deployment/cibseven --timeout=300s
start_forward cibseven 18080:8080 http://127.0.0.1:18080/engine-rest/engine 90 'default'

say '6/7 Start Quarkus (dev mode)'
m ssh -- "test -f '$MOUNT/pom.xml' && test -d '$MOUNT/src'" || fail 'Source mount is no longer available.'
MANAGE_APP=1
k apply -f k8s/app/
# Explicitly persist the port-collision fix and dev-friendly one-Pod update strategy.
k patch deployment app --type=merge -p '{"spec":{"strategy":{"type":"Recreate","rollingUpdate":null},"template":{"spec":{"enableServiceLinks":false}}}}'
k scale deployment/app --replicas=1
k rollout status deployment/app --timeout=300s
# An actual HTTP response is stronger than Running/Ready without a readiness probe.
for ((i=0;i<240;i++)); do
  kill -0 "$MOUNT_PID" 2>/dev/null || fail 'Source mount process exited.'
  if k exec deployment/app -- curl -fsSL --max-time 3 http://127.0.0.1:8081/q/dev/ >/dev/null 2>&1; then break; fi
  sleep 2
done
if [[ $i -eq 240 ]]; then
  k logs --tail=80 deployment/app >&2 || true
  fail 'Quarkus HTTP did not become ready.'
fi
start_forward app 18081:8081 http://127.0.0.1:18081/q/dev/ 30

say '7/7 All four services started'
k get deploy,sts,pods,pvc,svc
printf '\nCIB seven:  http://localhost:18080\nQuarkus:    http://localhost:18081/q/dev/\nArtemis:    http://localhost:18161/console\n\nKeep this script running. Ctrl+C stops Quarkus, mount and forwarding.\nLogs: %s\n' "$LOG_DIR"

# Keep the mount and forwards alive; if a connection dies, exit cleanly rather
# than silently leaving Quarkus with an unmounted source directory.
while true; do
  kill -0 "$MOUNT_PID" 2>/dev/null || fail 'Source mount exited.'
  m ssh -- "test -f '$MOUNT/pom.xml'" >/dev/null 2>&1 || fail 'Mounted pom.xml is unavailable.'
  # The most recent forward for each service is the one that passed its check.
  for service in artemis cibseven app; do
    case "$service" in artemis) port=18161;; cibseven) port=18080;; app) port=18081;; esac
    lsof -nP -iTCP:"$port" -sTCP:LISTEN >/dev/null 2>&1 || fail "Port forward for $service stopped; rerun the script."
  done
  sleep 5
done
