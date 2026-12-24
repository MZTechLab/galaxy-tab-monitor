#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")"
adbtab(){ adb -d "$@"; }
[ "$(adbtab shell getprop ro.product.model | tr -d '\r\n')" = GT-P7500 ] || exit 1
adbtab shell id | grep 'uid=0('
snapshot(){
 adbtab shell 'cat /proc/uptime; cat /sys/class/graphics/fb0/pan; ps | busybox grep -E "surfaceflinger|zygote|system_server|systemui"'
}
snapshot
if [ "${1:-}" = test ]; then
 path=/data/local/tmp/panel-demo-$$
 trap 'adbtab shell "busybox rm -f $path"' EXIT
 adbtab push panel "$path"
 adbtab shell "chmod 700 $path && $path"
 snapshot
 sleep 8
 snapshot
 adbtab shell "busybox rm -f $path"
fi
