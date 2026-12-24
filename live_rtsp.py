#!/usr/bin/python3
"""Bounded local RTSP test server plus full-duplex USB tunnel for Android 4.0."""
import argparse
import select
import socket
import threading
import os
from urllib.parse import urlparse
import gi

gi.require_version("Gst", "1.0")
gi.require_version("GstRtspServer", "1.0")
gi.require_version("GstRtsp", "1.0")
from gi.repository import Gst, GstRtsp, GstRtspServer, GLib


def tunnel(stop, port, listener=None):
    # The Android client initially tries UDP, then reconnects using interleaved
    # TCP if no RTP arrives. Only TCP crosses this USB tunnel.
    while not stop.is_set():
        try:
            connection = (listener.accept()[0] if listener else
                          socket.create_connection(("127.0.0.1", 27184), 2))
            with connection as usb:
                with socket.create_connection(("127.0.0.1", port), 2) as rtsp:
                    usb.settimeout(None)
                    rtsp.settimeout(None)
                    usb.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
                    rtsp.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
                    print("USB RTSP tunnel connected", flush=True)
                    while not stop.is_set():
                        ready, _, _ = select.select([usb, rtsp], [], [], 0.5)
                        ended = False
                        for source in ready:
                            data = source.recv(65536)
                            if not data:
                                ended = True
                                break
                            (rtsp if source is usb else usb).sendall(data)
                        if ended:
                            break
        except socket.timeout as error:
            if not listener and not stop.is_set():
                print("Tunnel retry:", error, flush=True)
        except OSError as error:
            if not stop.is_set():
                print("Tunnel retry:", error, flush=True)
        stop.wait(0.25)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--width", type=int, default=640)
    parser.add_argument("--height", type=int, default=400)
    parser.add_argument("--fps", type=int, default=25)
    parser.add_argument("--seconds", type=int, default=65)
    parser.add_argument("--listen", default="127.0.0.1", help="bind to one PC interface address")
    parser.add_argument("--port", type=int, default=8554)
    parser.add_argument("--tcp-only", action="store_true")
    parser.add_argument("--wifi-tunnel", help="PC interface for the tablet's TCP relay on port 8558")
    parser.add_argument("--direct", action="store_true", help="IP playback, without USB tunnel")
    parser.add_argument("--source", choices=["ball", "smpte", "window", "uri", "local-ts", "desktop"], default="ball")
    parser.add_argument("--origin", nargs=2, type=int, default=(0, 0), metavar=("X", "Y"))
    parser.add_argument("--uri", help="HTTP(S) media source or file:// URI")
    parser.add_argument("--window-id", type=lambda value: int(value, 0))
    parser.add_argument("--display", default=os.environ.get("DISPLAY", ":0"))
    args = parser.parse_args()
    if not (1 <= args.port <= 65535 and 16 <= args.width <= 1280 and 16 <= args.height <= 800 and
            1 <= args.fps <= 30 and 10 <= args.seconds <= 300):
        parser.error("test limits: 16..1280 x 16..800, 1..30 fps, 10..300 seconds")
    Gst.init(None)
    if args.source == "window" and (not args.window_id or args.window_id < 1):
        parser.error("--source window requires a positive --window-id")
    if args.source == "uri" and (not args.uri or
            urlparse(args.uri).scheme not in ("http", "https", "file")):
        parser.error("--source uri requires --uri with an HTTP(S) or file:// media URL")
    if args.source == "local-ts":
        source = ('udpsrc address=127.0.0.1 port=18555 caps="video/mpegts,systemstream=true,packetsize=188" '
                  '! tsdemux ! queue ! h264parse')
    elif args.source == "uri":
        # URI comes from user configuration, not from a shell command.
        escaped = args.uri.replace('\\', '\\\\').replace('"', '\\"')
        source = (f'uridecodebin uri="{escaped}" name=decode '
                  'decode. ! queue max-size-buffers=3 max-size-bytes=0 max-size-time=0 '
                  '! videoconvert ! deinterlace ! videoscale add-borders=true ! videorate')
    elif args.source == "desktop":
        x, y = args.origin
        if min(x, y) < 0:
            parser.error("--origin coordinates must be nonnegative")
        source = (f"ximagesrc name=desktop startx={x} starty={y} "
                  f"endx={x + args.width - 1} endy={y + args.height - 1} use-damage=false "
                  "! videoconvert ! videorate")
    elif args.source == "window":
        # Set the display in the element rather than interpolate untrusted strings.
        source = (f'ximagesrc name=desktop xid={args.window_id} use-damage=false show-pointer=false '
                  '! videoconvert ! videoscale ! videorate')
    else:
        source = f'videotestsrc is-live=true pattern={args.source}'
    server = GstRtspServer.RTSPServer()
    server.set_address(args.listen)
    server.set_service(str(args.port))
    factory = GstRtspServer.RTSPMediaFactory()
    if args.source == "local-ts":
        factory.set_launch(f"( {source} ! rtph264pay name=pay0 pt=96 config-interval=1 )")
    else:
        factory.set_launch(
            f'( {source} ! '
            f'video/x-raw,width={args.width},height={args.height},framerate={args.fps}/1,pixel-aspect-ratio=1/1 ! '
            'clockoverlay time-format="PC %H:%M:%S" font-desc="Sans 28" ! '
            f'x264enc tune=zerolatency speed-preset=ultrafast bitrate=2500 key-int-max={args.fps} '
            '! video/x-h264,profile=baseline ! rtph264pay name=pay0 pt=96 config-interval=1 )'
        )
    factory.set_shared(True)
    if args.tcp_only:
        factory.set_protocols(GstRtsp.RTSPLowerTrans.TCP)
    if args.source == "uri":
        def source_setup(decode, source):
            if source.find_property("is-live"):
                source.set_property("is-live", True)
        def configure_source(factory, media):
            media.get_element().get_by_name("decode").connect("source-setup", source_setup)
        factory.connect("media-configure", configure_source)
    if args.source in ("window", "desktop"):
        def set_display(factory, media):
            media.get_element().get_by_name("desktop").set_property("display-name", args.display)
        factory.connect("media-configure", set_display)
    server.get_mount_points().add_factory("/live", factory)
    if server.attach(None) == 0:
        raise RuntimeError(f"could not bind RTSP server on {args.listen}:{args.port}")
    stop = threading.Event()
    worker = None
    listener = None
    if args.wifi_tunnel:
        listener = socket.create_server((args.wifi_tunnel, 8558))
        listener.settimeout(0.5)
        worker = threading.Thread(target=tunnel, args=(stop, args.port, listener), daemon=True)
        worker.start()
    elif not args.direct:
        if args.listen != "127.0.0.1":
            parser.error("USB tunnel mode requires --listen 127.0.0.1")
        worker = threading.Thread(target=tunnel, args=(stop, args.port), daemon=True)
        worker.start()
    loop = GLib.MainLoop()
    GLib.timeout_add_seconds(args.seconds, lambda: (loop.quit(), False)[1])
    print(f"Live RTSP {args.width}x{args.height}@{args.fps}; limit {args.seconds}s", flush=True)
    try:
        loop.run()
    except KeyboardInterrupt:
        pass
    finally:
        stop.set()
        if worker:
            worker.join(timeout=3)
        if listener:
            listener.close()


if __name__ == "__main__":
    main()
