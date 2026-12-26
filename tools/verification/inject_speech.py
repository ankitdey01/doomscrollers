"""Play synthetic 48 kHz mono signed 16-bit PCM into the dedicated AVD only."""

import os
from pathlib import Path
import sys
import time

import grpc
import emulator_controller_pb2 as pb
import emulator_controller_pb2_grpc as api


def packets(audio):
    fmt = pb.AudioFormat(
        samplingRate=48000,
        mode=pb.AudioFormat.MODE_REAL_TIME,
        format=pb.AudioFormat.AUD_FMT_S16,
        channels=pb.AudioFormat.Mono,
    )
    # The emulator queues about 300 ms. Pace 20 ms packets to avoid overwrites.
    start = time.monotonic()
    for i in range(0, len(audio), 1920):
        time.sleep(max(0, start + i / 96000 - time.monotonic()))
        yield pb.AudioPacket(format=fmt, audio=audio[i:i + 1920])


def inject(audio):
    running = Path(os.environ["LOCALAPPDATA"]) / "Temp/avd/running"
    for path in running.glob("pid_*.ini"):
        avd = dict(line.split("=", 1) for line in path.read_text().splitlines() if "=" in line)
        if avd.get("avd.name") == "Doomscrollers_API_35" and avd.get("port.serial") == "5554":
            break
    else:
        raise RuntimeError("Dedicated test emulator not found")
    with grpc.insecure_channel("127.0.0.1:" + avd["grpc.port"]) as channel:
        api.EmulatorControllerStub(channel).injectAudio(
            packets(audio),
            metadata=(("authorization", "Bearer " + avd["grpc.token"]),),
            timeout=10 + len(audio) / 96000,
        )


if __name__ == "__main__":
    inject(Path(sys.argv[1]).read_bytes())
