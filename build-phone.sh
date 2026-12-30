#!/usr/bin/env bash
set -euo pipefail
umask 077
if [ -r "$HOME/Android/env37.sh" ]; then source "$HOME/Android/env37.sh"; fi
cd "$(dirname "$0")"
if [ "$(id -u)" = 0 ]; then echo "请在普通 Termux 会话下运行。" >&2; exit 2; fi
bash build-native.sh
gradle_cmd="${GRADLE_BIN:-gradle37}"
"$gradle_cmd" --offline :bridge:testDebugUnitTest :bridge:assembleRelease "$@"
bash sign-phone.sh
