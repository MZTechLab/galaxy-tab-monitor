#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
host=${TABLET_MONITOR_IP:?Set TABLET_MONITOR_IP to the computer LAN address}
[[ $host =~ ^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$ ]]
[ "$(adb -d shell getprop ro.product.model | tr -d '\r\n')" = GT-P7500 ]
if [ ! -s .tablet-monitor-token ]; then
    (umask 077; python3 -c 'import secrets; print(secrets.token_hex(16))' > .tablet-monitor-token)
fi
read -r token < .tablet-monitor-token
[[ $token =~ ^[a-f0-9]{32}$ ]]
bash build-live-video.sh
adb -d install -r build/live-video/live-video.apk
adb -d shell am start -f 0x18000000 -n pl.agentmonitor.live/.FastDisplayActivity \
    --ez configure true --es host "$host" --es touchToken "$token"
