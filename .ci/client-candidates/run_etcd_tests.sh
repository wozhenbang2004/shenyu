#!/usr/bin/env bash
set -euo pipefail

client_source=$(realpath "$1")
client_results=$(realpath "$2")
client_label=$3
client_tools="${RUNNER_TEMP:-/tmp}/shenyu-etcd-3.5.4"
mkdir -p "$client_tools" "$client_results"
if [[ ! -f "$client_tools/etcd-v3.5.4-linux-amd64.tar.gz" ]]; then
  curl --fail --location --retry 3 \
    https://github.com/etcd-io/etcd/releases/download/v3.5.4/etcd-v3.5.4-linux-amd64.tar.gz \
    --output "$client_tools/etcd-v3.5.4-linux-amd64.tar.gz"
fi
printf '%s  %s\n' b1091166153df1ee0bb29b47fb1943ef0ddf0cd5d07a8fe69827580a08134def \
  "$client_tools/etcd-v3.5.4-linux-amd64.tar.gz" | sha256sum --check
tar -xzf "$client_tools/etcd-v3.5.4-linux-amd64.tar.gz" -C "$client_tools"
client_etcd="$client_tools/etcd-v3.5.4-linux-amd64"
client_data=$(mktemp -d "$client_tools/data-${client_label}-XXXXXX")
"$client_etcd/etcd" --version
"$client_etcd/etcd" --name pr-etcd --data-dir "$client_data" \
  --listen-client-urls http://127.0.0.1:2379 --advertise-client-urls http://127.0.0.1:2379 \
  --listen-peer-urls http://127.0.0.1:52380 --initial-advertise-peer-urls http://127.0.0.1:52380 \
  --initial-cluster pr-etcd=http://127.0.0.1:52380 > "$client_results/${client_label}-etcd.log" 2>&1 &
client_etcd_pid=$!
client_cleanup() {
  client_status=$?
  trap - EXIT
  kill "$client_etcd_pid" 2>/dev/null || true
  wait "$client_etcd_pid" 2>/dev/null || true
  exit "$client_status"
}
trap client_cleanup EXIT
client_healthy=false
for client_attempt in $(seq 1 60); do
  if "$client_etcd/etcdctl" --endpoints=http://127.0.0.1:2379 endpoint health; then
    client_healthy=true
    break
  fi
  sleep 0.5
done
if [[ "$client_healthy" != true ]]; then
  cat "$client_results/${client_label}-etcd.log"
  exit 1
fi
cd "$client_source"
go test ./example/etcd_client -count=1 -v
