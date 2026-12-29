#!/bin/bash
# fix-usb-route.sh - make the phone's USB route to the PC a fallback behind
# Wi-Fi, so a native boot with the cable in still uses Wi-Fi for the
# internet. Images built from 2026-12-29 on already have it. Asks for your PIN.
set -euo pipefail
. "$(dirname "$0")/./lib/phone.sh"
phone_run --sudo fix-usb-route.sh
