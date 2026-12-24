#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"

audio=false
if [[ ${1:-} == --audio ]]; then
    audio=true
    shift
fi
if [ "$#" -ne 0 ]; then
    echo "Użycie: $0 [--audio]" >&2
    exit 2
fi

if [ ! -r .tablet-monitor-token ]; then
    echo "Brak sparowania z tabletem (.tablet-monitor-token)." >&2
    exit 1
fi
read -r AGENT_TOUCH_TOKEN < .tablet-monitor-token
if [[ ! $AGENT_TOUCH_TOKEN =~ ^[0-9a-f]{32}$ ]]; then
    echo "Nieprawidłowy klucz monitora." >&2
    exit 1
fi
export AGENT_TOUCH_TOKEN

exec 9>"${XDG_RUNTIME_DIR:-/tmp}/tablet-monitor-$UID.lock"
if ! flock -n 9; then
    echo "Monitor tabletu jest już uruchomiony." >&2
    exit 1
fi

layout=$(xrandr --listactivemonitors)
if ! awk 'NR > 1 { if ($NF == "DP-3-3" && $3 ~ /^2560\/[0-9]+x1440\//) main=1;
                          else if ($NF != "HDMI-1") other=1 }
          END { exit !(main && !other) }' <<<"$layout"; then
    echo "Układ monitorów różni się od konfiguracji tego skryptu." >&2
    exit 1
fi
if ! xrandr --current | awk '$1 == "HDMI-1" && $2 == "connected" { found=1 } END { exit !found }'; then
    echo "HDMI-1 nie jest wykryte. Zobacz MONITOR.md." >&2
    exit 1
fi

sender=
audio_sender=
audio_module=
cleanup() {
    local status=$?
    trap - EXIT
    trap '' INT TERM HUP
    if [ -n "$sender" ]; then
        kill "$sender" 2>/dev/null || true
        wait "$sender" 2>/dev/null || true
    fi
    if [ -n "$audio_sender" ]; then
        kill "$audio_sender" 2>/dev/null || true
        wait "$audio_sender" 2>/dev/null || true
    fi
    if [ -n "$audio_module" ]; then
        pactl unload-module "$audio_module" || status=1
    fi
    if ! xrandr --output HDMI-1 --transform none --off \
                --output DP-3-3 --pos 0x0 --primary --fb 2560x1440; then
        echo "Nie udało się przywrócić pojedynczego monitora." >&2
        status=1
    fi
    exit "$status"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
trap 'exit 129' HUP

xrandr --fb 3840x1440 --output HDMI-1 --mode 1024x768 \
    --scale-from 1280x720 --pos 0x0 --output DP-3-3 --pos 1280x0 --primary
if ! xrandr --listactivemonitors | awk '$NF == "HDMI-1" && $3 ~ /^1280\/[0-9]+x720\/[0-9]+\+0\+0$/ { found=1 } END { exit !found }'; then
    echo "Nie udało się aktywować lewego ekranu 1280×720." >&2
    exit 1
fi

listen_ip=${TABLET_MONITOR_IP:?Set TABLET_MONITOR_IP to the computer LAN address}
if "$audio"; then
    audio_module=$(pactl load-module module-null-sink sink_name=tablet_monitor \
        sink_properties=device.description=Tablet_Monitor rate=44100 channels=2)
    /usr/bin/python3 tablet_audio.py "$listen_ip" tablet_monitor.monitor 9>&- &
    audio_sender=$!
    echo "Dźwięk: wybierz Tablet Monitor jako wyjście wybranej aplikacji."
fi

/usr/bin/python3 fast_display.py --listen "$listen_ip" \
    --capture 1280x720 --size "${TABLET_MONITOR_SIZE:-960x540}" \
    --quality "${TABLET_MONITOR_QUALITY:-82}" --seconds 0 9>&- &
sender=$!
if "$audio"; then
    wait -n "$sender" "$audio_sender"
else
    wait "$sender"
fi
