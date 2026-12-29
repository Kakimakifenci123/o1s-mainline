#!/bin/bash
# Phone side of the Steam installer; runs as the phone user. Needs
# phone-steam-setup.sh, gtk2/ and o1s-fex-vk next to it. STEAM_FEX=0 skips
# x86 support, MANGOHUD_BUILD=0 skips the MangoHud overlay.
D=$(cd "$(dirname "$0")" && pwd)
STEAM_FEX=${STEAM_FEX:-1} MANGOHUD_BUILD=${MANGOHUD_BUILD:-1} exec bash "$D/phone-steam-setup.sh"
