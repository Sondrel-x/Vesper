"""Recover only pauses owned by the benchmark. Never launch a campaign here."""
from contextlib import contextmanager
from pathlib import Path
import os
import subprocess
import sys
import time

from batch_paths import refuse_links


def change(command, action, machine):
    for attempt in range(3):
        try:
            subprocess.run([command, action, "--machine", machine], check=True, timeout=90)
            return
        except (OSError, subprocess.SubprocessError):
            if attempt == 2:
                raise
            time.sleep(5)


def startup(machine, args=None):
    import winreg
    name = "VesperBenchResume-" + machine
    with winreg.CreateKey(winreg.HKEY_CURRENT_USER,
                          r"Software\Microsoft\Windows\CurrentVersion\Run") as key:
        if args:
            line = subprocess.list2cmdline(args)
            if len(line) > 260:
                raise ValueError("Recovery command too long")
            winreg.SetValueEx(key, name, 0, winreg.REG_SZ, line)
        else:
            try:
                winreg.DeleteValue(key, name)
            except FileNotFoundError:
                pass


def arm(machine):
    args = [sys.executable, "-B", str(Path(__file__).resolve()), machine]
    startup(machine, args)
    subprocess.Popen(args, creationflags=subprocess.CREATE_NO_WINDOW,
                     stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


@contextmanager
def ownership(home, machine, command, state, recovery=False):
    import msvcrt
    marker = home / ("bench-resume-" + machine)
    lock = marker.with_suffix(".lock")
    refuse_links(marker, lock)
    with lock.open("a+b") as handle:
        # Windows releases the byte lock even on console close or process death.
        while True:
            try:
                msvcrt.locking(handle.fileno(), msvcrt.LK_NBLCK, 1)
                break
            except PermissionError:
                if not recovery:
                    raise
                time.sleep(5)
        if recovery:
            if marker.exists():
                change(command, "resume", machine)
                marker.unlink()
            startup(machine)
            yield
            return
        import json
        paused = machine in json.loads(state.read_bytes())["paused_machines"]
        owned = marker.exists() or not paused
        try:
            if owned:
                arm(machine)
                marker.touch()
                if not paused:
                    change(command, "pause", machine)
            yield
        finally:
            if owned and marker.exists():
                try:
                    change(command, "resume", machine)
                    marker.unlink()
                except (OSError, subprocess.SubprocessError) as exc:
                    print(f"Control resume pending: {exc}. Recovery will retry. Manual: vctl resume --machine {machine}")


if __name__ == "__main__":
    machine = sys.argv[1]
    if machine not in ("desktop", "laptop"):
        sys.exit(1)
    home = Path(os.environ["LOCALAPPDATA"]) / "VesperControl"
    import shutil
    ctl = home / "bin/vctl.cmd"
    while True:
        try:
            with ownership(home, machine, str(ctl) if ctl.is_file() else shutil.which("vctl") or "vctl",
                           None, recovery=True):
                break
        except (OSError, subprocess.SubprocessError):
            time.sleep(60)
