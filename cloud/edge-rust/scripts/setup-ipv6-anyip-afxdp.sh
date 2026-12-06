#!/usr/bin/env bash
# PulseNet Bare-Metal Linux IPv6 AnyIP + AF_XDP Kernel-Bypass Host Blueprint
#
# Dry-run by default: prints exact Linux commands without mutating the host.
# Pass APPLY=true on a dedicated Linux bare-metal node to execute.

set -euo pipefail

APPLY="${APPLY:-false}"
ANYIP_PREFIX="${ANYIP_PREFIX:-2001:db8:cafe::/64}"
NIC_IFACE="${NIC_IFACE:-eth0}"
BIN_PATH="${BIN_PATH:-/usr/local/bin/pulsenet-edge-rust}"

run_or_echo() {
  if [[ "$APPLY" == "true" ]]; then
    echo "[EXEC] $*"
    eval "$@"
  else
    echo "[DRY-RUN] $*"
  fi
}

echo "=== PulseNet High-Density Linux Host Setup (APPLY=$APPLY) ==="
echo "Target NIC: $NIC_IFACE | IPv6 AnyIP Prefix: $ANYIP_PREFIX"
echo

echo "# 1. Route entire IPv6 /64 locally (AnyIP) to bypass 65,535 IPv4 ephemeral port limits"
run_or_echo "sudo ip -6 route replace local $ANYIP_PREFIX dev lo"

echo "# 2. Allow binding to non-local AnyIP addresses & raise socket backlog/buffers"
run_or_echo "sudo sysctl -w net.ipv6.ip_nonlocal_bind=1"
run_or_echo "sudo sysctl -w net.core.somaxconn=65535"
run_or_echo "sudo sysctl -w net.core.netdev_max_backlog=250000"
run_or_echo "sudo sysctl -w net.ipv4.tcp_max_syn_backlog=65535"

echo "# 3. Pin a dedicated NIC RX/TX queue for single-core AF_XDP zero-copy polling"
run_or_echo "sudo ethtool -L $NIC_IFACE combined 1"
run_or_echo "sudo ethtool -G $NIC_IFACE rx 4096 tx 4096"

echo "# 4. Grant minimal POSIX capabilities for AF_XDP without running the daemon as root"
run_or_echo "sudo setcap cap_net_raw,cap_net_admin,cap_bpf+eip $BIN_PATH"

echo
echo "Complete. Re-run with APPLY=true on a dedicated bare-metal Linux edge PoP to apply."
