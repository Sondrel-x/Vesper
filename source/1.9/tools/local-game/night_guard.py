"""Shared controls for isolated night runs."""
import ctypes
import os
import sys
import time
from pathlib import Path


def mains():
    if os.name != "nt":
        return "unknown"
    status = ctypes.create_string_buffer(12)
    if ctypes.windll.kernel32.GetSystemPowerStatus(status):
        return {0: "battery", 1: "mains"}.get(status.raw[0], "unknown")
    return "unknown"


def quit_requested():
    if os.name == "nt" and sys.stdin.isatty():
        import msvcrt
        while msvcrt.kbhit():
            if msvcrt.getwch().lower() == "q":
                return True
    return False


def check_power():
    if "VESPER_UNTIL" in os.environ:
        supply = mains()
        if os.getenv("VESPER_POWER_LOG"):
            with Path(os.environ["VESPER_POWER_LOG"]).open("a") as log:
                print(time.strftime("%Y-%m-%d %H:%M:%S"), supply, file=log)
        if supply == "battery":
            sys.exit(23)


def check(reserve=0, boundary=True):
    if boundary and quit_requested():
        sys.exit(20)
    check_power()
    if time.time() + reserve >= float(os.getenv("VESPER_UNTIL", "inf")):
        sys.exit(21)


def wait(reason):
    boundary = not os.getenv("VESPER_PAIR")
    check(boundary=boundary)
    message = f"Waiting for {reason}. Checking again in 30 seconds."
    print(message, flush=True)
    # Matrix captures both runner streams for crash diagnosis. Mirror waits to the owner.
    if not boundary and os.name == "nt" and not sys.stdout.isatty() and sys.stdin.isatty():
        try:
            with open("CONOUT$", "w") as console:
                print(message, file=console)
        except OSError:
            pass
    time.sleep(max(0, min(30, float(os.environ["VESPER_UNTIL"]) - time.time())))
    check(boundary=boundary)
