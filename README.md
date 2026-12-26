# Samsung Galaxy Tab 10.1 as a second monitor

[Polska wersja](README.pl.md)

![Diagram of the Linux host and Android tablet, with Wi-Fi video, touch and audio, plus the separate USB experiment.](docs/architecture.png)

Reuse the Samsung GT-P7500 (Tegra 2, Android 4.0.4) as a second display for a Linux X11 desktop. Drag windows onto the tablet, tap and drag with one finger, and scroll with two fingers. The receiver can start with Android and wait for the computer. No browser is needed on the tablet.

## Build and run on Linux

You need an X11 session, RandR, ADB, Python 3 with PyGObject, GStreamer (including X11 capture, JPEG and RTSP server), python-xlib and XTEST. Audio additionally needs PulseAudio and `parec`. Build the APK with JDK 17, Android SDK platform 35 and Build Tools 35.0.0. The output APK targets API 15 and is signed for Android 4.0. `ANDROID_SDK_ROOT` and `JAVA_BUILD_BIN` override tool locations.

1. Enable USB debugging and connect one GT-P7500.
2. Set `TABLET_MONITOR_IP` to the **computer's** address reachable from the tablet. The address below is a documentation placeholder.
3. Run the pairing script. It builds and installs the receiver, generates a local key, saves the address on the tablet and enables boot launch.
4. Configure the second output as described under Display layout. Run the sender manually when needed.

```bash
export TABLET_MONITOR_IP=192.0.2.10
./pair-tablet.sh
./start-tablet-monitor.sh          # video and touch
./start-tablet-monitor.sh --audio  # alternatively, include audio
```

With audio enabled, route the chosen application to **Tablet Monitor** in the PulseAudio playback mixer. If a browser was started before PulseAudio was available, reloading the video tab may reconnect it. Ctrl+C stops the sender, removes the temporary audio output and restores one monitor. The tablet returns to waiting. Audio and video use independent buffers and have no calibrated sync.

```bash
TABLET_MONITOR_SIZE=640x360 TABLET_MONITOR_QUALITY=60 ./start-tablet-monitor.sh
```

The default is 960×540 for sharper text. The 640×360 profile trades resolution for speed. To disable boot launch, run `adb -d shell pm disable pl.agentmonitor.live/.MonitorBootReceiver`; use `pm enable` to restore it. Reconnection was tested. A full Android reboot was not tested after enabling boot launch, and the lock screen may require manual unlocking.

## Display layout

The start script is tailored to the tested X11 layout: main output `DP-3-3` (2560×1440), forced HDMI output `HDMI-1` on the left, laptop panel off. Adapt the output names and geometry for your machine. Check `xrandr --listmonitors` and `/sys/class/drm/card*-*/status` first.

The logical RandR monitor alone displayed the image, but Yakuake behaved as if the desktop were one work area. Forcing the actual HDMI connector on gave apps a distinct output and resolved the observed problem. The driver accepted 1024×768 but rejected direct 1280×720. The script uses `--scale-from 1280x720` and captures that 16:9 desktop region directly. No HDMI dummy adapter was used. A dummy adapter is an alternative when the driver cannot force a disconnected output.

On the test computer we wrote `on` to the matching HDMI connector's `status` file with root privileges, then ran the script. Use your own connector path. To undo the force, write `detect` to the same file. The script switches off the HDMI output at exit but leaves the DRM detection override available for the next run. Do not copy the path from an unrelated machine.

```bash
# Example only. Replace cardX-HDMI-A-Y with your connector.
echo on | sudo tee /sys/class/drm/cardX-HDMI-A-Y/status
# Undo the detection override when you no longer need it:
echo detect | sudo tee /sys/class/drm/cardX-HDMI-A-Y/status
```

If a small HDMI display reappears after reconnecting a dock or an external monitor, the desktop may have re-enabled the forced connector. Check `xrandr --listactivemonitors` and turn off only the tablet output with `xrandr --output HDMI-1 --off`. Use `detect` as shown above to remove the override. On the test system, reconnecting the dock also changed the RandR name of the external monitor. Check the current output names before running the layout script. If Firefox plays video silently while the system test sound works, check `pactl list short sink-inputs` during playback. Reloading the video tab restored its PulseAudio stream in the tested session.

## Transport and measured results

| Path | Implementation | Result |
| --- | --- | --- |
| Wi-Fi, interactive desktop | GStreamer captures the left X11 region, sends length-prefixed JPEG over TCP 8560 and waits for the tablet's draw acknowledgement. The capture queue keeps only the latest frame. | 640×360: about 8–10 fps, 130–155 ms capture-to-ack. 960×540: about 5–6 fps, around 200 ms. The metric includes the return path and is not physical LCD latency. |
| Wi-Fi, touch and audio | The tablet returns touch events on the image connection. XTEST converts them to mouse and scroll events. Optional PCM stereo at 44.1 kHz uses TCP 8561 and Android AudioTrack. | Tapping and two-finger scroll confirmed. The audio path was confirmed by a system bell and browser playback. |
| Wi-Fi, RTSP experiment | GStreamer sends H.264/RTP. Direct RTSP used UDP media; a separate relay also tested interleaved TCP over Wi-Fi. | NVIDIA hardware decoding of synthetic 1280×800 at about 30 fps. Stock MediaPlayer buffering put interactive delay in the seconds range. |
| USB, RTSP experiment | ADB forwards host TCP 27184 to the tablet. The APK relays MediaPlayer RTSP to the PC server. Media uses interleaved TCP after the Android player falls back from UDP. | Synthetic 1280×800 at about 30 fps using `OMX.Nvidia.h264.decode`. Separate experiment from the interactive JPEG sender. |

The Wi-Fi sender and receiver share a local token, with plaintext transport. Run on a trusted LAN and keep the ports away from public networks. The USB experiment below uses a loopback listener.

```bash
adb -d forward tcp:27184 tcp:27184
/usr/bin/python3 live_rtsp.py --width 1280 --height 800 --fps 30 --seconds 65
# In another terminal while the server is running:
adb -d shell am start -n pl.agentmonitor.live/.LiveActivity --ez rtsp true --ei seconds 70
# After testing:
adb -d forward --remove tcp:27184
```

## What we learned

Direct framebuffer writes and a single pan displayed a test panel. The program later restored the original framebuffer, which contained the Samsung splash. Unchanged process IDs and increasing uptime ruled out a reboot during that test. Tegra's scanout address changed even when fbdev's reported pan stayed at 0,0. A normal Android Surface was therefore a better receiver than repeatedly forcing fbdev.

The old Android system bar occupied 48 pixels in the RTSP Activity. The user reported it was no longer visible in the JPEG mode. A 16:9 desktop retains its proportions on the 16:10 tablet with letterboxing. RTSP is viable for viewing video, while JPEG is more responsive for desktop interaction. A native H.264 receiver with a short queue remains an experiment. A Linux port found for a related Wi-Fi variant did not establish compatibility with the GT-P7500, so we kept Android.

The optional screen settings helper can extend the Android screen timeout, but the normal receiver uses a window keep-awake flag. Standalone fbdev diagnostic sources are archived here; `test-panel.sh` expects a separately built ARM binary (`zig cc -target arm-linux-musleabi -mcpu=cortex_a9-neon -Os -static panel.c -o panel`). Several optional application boot receivers were disabled on the test tablet; this device-specific cleanup is not part of pairing.

## Windows port idea

The Android receiver and wire protocol can stay the same. A Windows sender would need a separate display via an HDMI dummy adapter or an [IddCx indirect display driver](https://learn.microsoft.com/en-us/windows-hardware/drivers/display/indirect-display-driver-model-overview), capture that display through [DXGI Desktop Duplication](https://learn.microsoft.com/en-us/windows/win32/direct3ddxgi/desktop-dup-api), and replace XTEST and PulseAudio with Windows input and audio APIs. Windows support was not built or tested.
