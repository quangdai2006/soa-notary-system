#!/usr/bin/env bash
set -e
PROJECT_ROOT="$(dirname "$(dirname "${BASH_SOURCE[0]}")")"
LOG_DIR="$HOME/soa-notary-logs"
mkdir -p "$LOG_DIR"
WSL_IP=$(hostname -I | awk '{print $1}')

echo "=== KHOI DONG CUM SOA TREN WSL2 ($WSL_IP) ==="
pkill -f 'soa-broker|service-fingerprint|service-notary' 2>/dev/null || true
sleep 1

nohup java -jar "$PROJECT_ROOT/soa-broker/target/soa-broker-1.0.0.jar" "$WSL_IP" 1099 > "$LOG_DIR/broker.log" 2>&1 &
sleep 2
nohup java -jar "$PROJECT_ROOT/service-fingerprint/target/service-fingerprint-1.0.0.jar" "$WSL_IP" 1099 "$WSL_IP" 2001 fp-node-1 > "$LOG_DIR/fp.log" 2>&1 &
nohup java -jar "$PROJECT_ROOT/service-notary/target/service-notary-1.0.0.jar" "$WSL_IP" 1099 "$WSL_IP" 2003 notary-node-1 > "$LOG_DIR/notary.log" 2>&1 &
sleep 2
head -n 10 "$LOG_DIR/broker.log" "$LOG_DIR/fp.log" "$LOG_DIR/notary.log"