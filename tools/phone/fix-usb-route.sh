#!/bin/bash
# Phone side of tools/fix-usb-route.sh; runs as root. Rewrites usb0's
# networkd config so the route to the PC is only a fallback behind Wi-Fi
# (images built before 2026-12-29 used metric 0, which sent all traffic to
# the PC on a native boot with the cable in). Same file as build-rootfs.sh.
set -euo pipefail
cat > /etc/systemd/network/10-usb.network <<'NET'
[Match]
Name=usb0

[Network]
Address=10.21.0.2/24
DNS=1.1.1.1
# The root filesystem can be an NBD device behind usb0 (tethered boot):
# never drop the address while networkd (re)starts or stops.
KeepConfiguration=yes

# Internet through the PC only as a fallback: Wi-Fi (metric 600) wins
# whenever it is up, so a native boot on USB still uses Wi-Fi.
[Route]
Gateway=10.21.0.1
Metric=2000
NET
networkctl reload
# KeepConfiguration keeps the old metric-0 route; drop it (no-op if gone).
ip route del default via 10.21.0.1 dev usb0 metric 0 2>/dev/null || true
ip route show default
echo installed
