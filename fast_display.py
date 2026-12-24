#!/usr/bin/python3
"""Stream the latest X11 frame. One frame can be outstanding per client."""
import argparse
import hmac
import os
import socket
import struct
import time

import gi
gi.require_version("Gst", "1.0")
from gi.repository import Gst


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--listen", required=True)
    parser.add_argument("--seconds", type=int, default=300)
    parser.add_argument("--capture", choices=("1024x768", "1280x720"), default="1024x768")
    parser.add_argument("--size", choices=("1024x768", "800x600", "640x480", "1280x720", "960x540", "800x450", "640x360"),
                        default="1024x768")
    parser.add_argument("--quality", type=int, choices=range(1, 101), default=70,
                        metavar="1..100")
    args = parser.parse_args()
    token = os.environ.get("AGENT_TOUCH_TOKEN")
    pointer = None
    if token:
        from Xlib import X, display
        from Xlib.ext import xtest
        pointer = display.Display()
    width, height = map(int, args.size.split("x"))
    capture_width, capture_height = map(int, args.capture.split("x"))
    if width * capture_height != height * capture_width:
        parser.error("capture and output must have the same aspect ratio")
    Gst.init(None)
    pipeline = Gst.parse_launch(
        f"ximagesrc startx=0 starty=0 endx={capture_width - 1} "
        f"endy={capture_height - 1} use-damage=false "
        "! video/x-raw,framerate=30/1 ! videoconvert ! videoscale "
        f"! video/x-raw,width={width},height={height},pixel-aspect-ratio=1/1 "
        f"! jpegenc quality={args.quality} "
        "! appsink name=frames drop=true max-buffers=1 sync=false"
    )
    frames = pipeline.get_by_name("frames")
    try:
        with socket.create_server((args.listen, 8560)) as server:
            server.settimeout(1)
            deadline = time.monotonic() + args.seconds if args.seconds else float("inf")
            print("Waiting on TCP 8560", flush=True)
            while time.monotonic() < deadline:
                try:
                    client, _ = server.accept()
                except socket.timeout:
                    continue
                with client, client.makefile("rb") as reply:
                    client.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
                    client.settimeout(3)
                    if token:
                        try:
                            if not hmac.compare_digest(reply.read(32), token.encode("ascii")):
                                continue
                        except OSError:
                            continue
                    pressed = False
                    pipeline.set_state(Gst.State.PLAYING)
                    clock = pipeline.get_pipeline_clock()
                    batch = []
                    batch_start = time.monotonic()
                    try:
                        while time.monotonic() < deadline:
                            sample = frames.emit("try-pull-sample", Gst.SECOND)
                            if sample is None:
                                raise RuntimeError("No X11 frames captured")
                            buffer = sample.get_buffer()
                            data = buffer.extract_dup(0, buffer.get_size())
                            client.sendall(struct.pack("!I", len(data)) + data)
                            message = reply.read(1)
                            while pointer and message in (b"\x02", b"\x03", b"\x04", b"\x05", b"\x06"):
                                coordinates = reply.read(4)
                                if len(coordinates) != 4:
                                    raise OSError("Incomplete touch event")
                                x, y = struct.unpack("!HH", coordinates)
                                if x < capture_width and y < capture_height:
                                    xtest.fake_input(pointer, X.MotionNotify, x=x, y=y)
                                    if message == b"\x02" and not pressed:
                                        xtest.fake_input(pointer, X.ButtonPress, 1)
                                        pressed = True
                                    elif message == b"\x04" and pressed:
                                        xtest.fake_input(pointer, X.ButtonRelease, 1)
                                        pressed = False
                                    elif message in (b"\x05", b"\x06"):
                                        button = 4 if message == b"\x05" else 5
                                        xtest.fake_input(pointer, X.ButtonPress, button)
                                        xtest.fake_input(pointer, X.ButtonRelease, button)
                                    pointer.flush()
                                    print(f"Touch {message[0]} at {x},{y}", flush=True)
                                message = reply.read(1)
                            if message != b"\x01":
                                break
                            age = clock.get_time() - pipeline.get_base_time() - buffer.pts
                            batch.append(age / Gst.MSECOND)
                            if len(batch) == 30:
                                fps = len(batch) / (time.monotonic() - batch_start)
                                print(f"{fps:.1f} fps, capture to draw ack avg={sum(batch)/len(batch):.0f} ms",
                                      flush=True)
                                batch.clear()
                                batch_start = time.monotonic()
                    except OSError as error:
                        print(error, flush=True)
                    finally:
                        if pressed:
                            xtest.fake_input(pointer, X.ButtonRelease, 1)
                            pointer.flush()
                        pipeline.set_state(Gst.State.NULL)
    finally:
        pipeline.set_state(Gst.State.NULL)


if __name__ == "__main__":
    main()
