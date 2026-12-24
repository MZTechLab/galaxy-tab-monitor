#!/usr/bin/python3
"""Forward PCM from one PulseAudio monitor to the paired tablet."""
import hmac
import os
import signal
import socket
import subprocess
import sys


def main():
    def stop(signum, frame):
        raise SystemExit(0)

    signal.signal(signal.SIGTERM, stop)
    address, source = sys.argv[1:]
    token = os.environ["AGENT_TOUCH_TOKEN"].encode("ascii")
    with socket.create_server((address, 8561)) as server:
        while True:
            client, _ = server.accept()
            with client, client.makefile("rb") as request:
                client.settimeout(3)
                try:
                    if not hmac.compare_digest(request.read(len(token)), token):
                        continue
                    with subprocess.Popen(
                        ["parec", "--raw", "--format=s16le", "--rate=44100", "--channels=2",
                         "--latency-msec=40", "--device=" + source],
                        stdout=subprocess.PIPE,
                    ) as capture:
                        sent = 0
                        try:
                            while block := capture.stdout.read(3528):
                                client.sendall(block)
                                sent += len(block)
                                if sent == 176400:
                                    print("Tablet audio: 1 second of PCM delivered", flush=True)
                        finally:
                            if capture.poll() is None:
                                capture.terminate()
                except OSError:
                    continue


if __name__ == "__main__":
    main()
