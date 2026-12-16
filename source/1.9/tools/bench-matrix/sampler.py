#!/usr/bin/env python3
"""Sidecar resource sampler for one local benchmark run (Windows, stdlib only).

Waits for the test game (a java.exe whose command line holds the test user name), then once a second records:
  process CPU % (of all logical cores), process working set and private bytes (MiB),
  GPU utilisation %, VRAM used (MiB, whole GPU), graphics clock, power (W) and temperature from nvidia-smi.
Stops when the process exits (or after --max seconds) and writes <out>.csv plus <out>.json with averages,
95th percentiles and peaks. Background activity is recorded too, so a run disturbed by other work on the PC can be
rerun: CPU used by everything except the game (system busy % minus the game's %), whether the game window had focus, and
whether there was keyboard/mouse input. `disturbed` (with reasons) is set when other programs used more than 10% of the CPU
on average or 25% at the 95th percentile, or when someone used the PC with another window in front for over 20% of the run. VRAM is whole-GPU use: the idle value before the game started is recorded as
`vram_idle_mib`, so `vram_game_mib` = peak minus idle.

  py sampler.py --out results/run1/resources --match VesperLocalTest [--wait 120] [--max 600]
"""
import argparse, csv, ctypes, ctypes.wintypes as wt, json, os, subprocess, time

k32 = ctypes.WinDLL("kernel32", use_last_error=True)
psapi = ctypes.WinDLL("psapi", use_last_error=True)
PROCESS_QUERY_LIMITED_INFORMATION, SYNCHRONIZE = 0x1000, 0x00100000

class PMC(ctypes.Structure):
    _fields_ = [("cb", wt.DWORD), ("PageFaultCount", wt.DWORD), ("PeakWorkingSetSize", ctypes.c_size_t),
                ("WorkingSetSize", ctypes.c_size_t), ("QuotaPeakPagedPoolUsage", ctypes.c_size_t),
                ("QuotaPagedPoolUsage", ctypes.c_size_t), ("QuotaPeakNonPagedPoolUsage", ctypes.c_size_t),
                ("QuotaNonPagedPoolUsage", ctypes.c_size_t), ("PagefileUsage", ctypes.c_size_t),
                ("PeakPagefileUsage", ctypes.c_size_t), ("PrivateUsage", ctypes.c_size_t)]

def find_pid(match):
    ps = ("Get-CimInstance Win32_Process -Filter \"Name='java.exe' or Name='javaw.exe'\" | "
          "ForEach-Object { \"$($_.ProcessId)`t$($_.CommandLine)\" }")
    out = subprocess.run(["powershell", "-NoProfile", "-Command", ps], capture_output=True, text=True, timeout=60).stdout
    for line in out.splitlines():
        pid, _, cmd = line.partition("\t")
        if pid.strip().isdigit() and match.lower() in cmd.lower():
            return int(pid)
    return None

def cpu_times(h):
    c, e, k, u = (wt.FILETIME() for _ in range(4))
    if not k32.GetProcessTimes(h, ctypes.byref(c), ctypes.byref(e), ctypes.byref(k), ctypes.byref(u)):
        return None
    ft = lambda f: (f.dwHighDateTime << 32 | f.dwLowDateTime) / 1e7
    return ft(k) + ft(u)

def memory(h):
    m = PMC(); m.cb = ctypes.sizeof(PMC)
    if not psapi.GetProcessMemoryInfo(h, ctypes.byref(m), m.cb):
        return None, None
    return m.WorkingSetSize / 1048576, m.PrivateUsage / 1048576

class LASTINPUT(ctypes.Structure):
    _fields_ = [("cbSize", wt.UINT), ("dwTime", wt.DWORD)]
u32 = ctypes.WinDLL("user32", use_last_error=True)

def system_times():
    i, k, u = wt.FILETIME(), wt.FILETIME(), wt.FILETIME()
    if not k32.GetSystemTimes(ctypes.byref(i), ctypes.byref(k), ctypes.byref(u)): return None
    ft = lambda f: (f.dwHighDateTime << 32 | f.dwLowDateTime) / 1e7
    return ft(i), ft(k) + ft(u)  # kernel time includes idle time

def foreground_pid():
    pid = wt.DWORD(); h = u32.GetForegroundWindow()
    if not h: return None
    u32.GetWindowThreadProcessId(h, ctypes.byref(pid)); return pid.value

def last_input():
    li = LASTINPUT(); li.cbSize = ctypes.sizeof(LASTINPUT)
    return li.dwTime if u32.GetLastInputInfo(ctypes.byref(li)) else None

# Thresholds for "disturbed" (percent of all logical cores; one busy core on a 12-thread CPU is ~8%).
OTHER_AVG, OTHER_P95, BUSY_FRAC = 10.0, 25.0, 0.20

def disturbance(rows):
    """rows: [other_cpu_pct, game_focused(0/1), user_input(0/1)] per sample -> summary dict with disturbed + reasons."""
    other = sorted(r[0] for r in rows if r[0] is not None)
    if not other: return {"other_cpu_pct": None, "focus_frac": None, "input_frac": None, "disturbed": None, "reasons": []}
    avg = sum(other) / len(other); p95 = other[min(len(other) - 1, int(len(other) * 0.95))]
    focus = sum(1 for r in rows if r[1]) / len(rows)
    busy = sum(1 for r in rows if r[2] and not r[1]) / len(rows)  # someone used another window
    reasons = []
    if avg > OTHER_AVG: reasons.append(f"other programs used {avg:.0f}% CPU on average")
    if p95 > OTHER_P95: reasons.append(f"other programs peaked at {p95:.0f}% CPU (p95)")
    if busy > BUSY_FRAC: reasons.append(f"PC in use in another window {busy:.0%} of the run")
    return {"other_cpu_pct": {"avg": round(avg, 1), "p95": round(p95, 1)}, "focus_frac": round(focus, 2),
            "input_frac": round(sum(1 for r in rows if r[2]) / len(rows), 2), "disturbed": bool(reasons), "reasons": reasons}

def alive(h):
    code = wt.DWORD()
    return k32.GetExitCodeProcess(h, ctypes.byref(code)) and code.value == 259  # STILL_ACTIVE

GPU_Q = "utilization.gpu,memory.used,clocks.gr,power.draw,temperature.gpu"
def gpu():
    try:
        out = subprocess.run(["nvidia-smi", f"--query-gpu={GPU_Q}", "--format=csv,noheader,nounits"],
                             capture_output=True, text=True, timeout=10).stdout.splitlines()[0]
        return [float(x) if x.strip().replace(".", "", 1).isdigit() else None for x in out.split(",")]
    except Exception:
        return [None] * 5

def stats(values):
    v = sorted(x for x in values if x is not None)
    if not v: return {"avg": None, "p95": None, "max": None}
    return {"avg": round(sum(v) / len(v), 1), "p95": round(v[min(len(v) - 1, int(len(v) * 0.95))], 1), "max": round(v[-1], 1)}

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", required=True); ap.add_argument("--match", default="VesperLocalTest")
    ap.add_argument("--wait", type=int, default=180); ap.add_argument("--max", type=int, default=900)
    ap.add_argument("--skip", type=int, default=0, help="ignore the first N seconds after the game appears (loading)")
    a = ap.parse_args()
    idle = gpu()[1]
    end = time.time() + a.wait; pid = None
    while time.time() < end and pid is None:
        pid = find_pid(a.match)
        if pid is None: time.sleep(2)
    summary = {"pid": pid, "vram_idle_mib": idle, "logical_cpus": os.cpu_count()}
    rows = []
    if pid:
        h = k32.OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION | SYNCHRONIZE, False, pid)
        t0 = time.time(); last_t, last_cpu = t0, cpu_times(h)
        last_sys, last_in = system_times(), last_input()
        while alive(h) and time.time() - t0 < a.max:
            time.sleep(1)
            now, c = time.time(), cpu_times(h)
            if c is None: break
            cpu = 100 * (c - last_cpu) / max(1e-6, now - last_t) / os.cpu_count()
            last_t, last_cpu = now, c
            ws, priv = memory(h)
            sys_t, inp = system_times(), last_input()
            other = None
            if sys_t and last_sys and sys_t[1] > last_sys[1]:
                busy = 100 * (1 - (sys_t[0] - last_sys[0]) / (sys_t[1] - last_sys[1]))
                other = round(max(0.0, busy - cpu), 1)
            focused = 1 if foreground_pid() == pid else 0
            typed = 1 if inp is not None and last_in is not None and inp != last_in else 0
            last_sys, last_in = sys_t, inp
            rows.append([round(now - t0, 1), round(cpu, 1), ws and round(ws), priv and round(priv), *gpu(), other, focused, typed])
        k32.CloseHandle(h)
    head = ["t", "cpu_pct", "ram_ws_mib", "ram_private_mib", "gpu_pct", "vram_mib", "gpu_clock_mhz", "power_w", "gpu_temp_c",
            "other_cpu_pct", "game_focused", "user_input"]
    os.makedirs(os.path.dirname(os.path.abspath(a.out)), exist_ok=True)
    with open(a.out + ".csv", "w", newline="") as f:
        w = csv.writer(f); w.writerow(head); w.writerows(rows)
    use = [r for r in rows if r[0] >= a.skip] or rows
    for i, k in enumerate(head[1:9], 1):
        summary[k] = stats([r[i] for r in use])
    summary["background"] = disturbance([r[9:12] for r in use])
    vmax = summary["vram_mib"]["max"]
    summary["vram_game_mib"] = round(vmax - idle, 0) if vmax is not None and idle is not None else None
    summary["samples"] = len(use)
    with open(a.out + ".json", "w") as f: json.dump(summary, f, indent=1)
    print(json.dumps({k: summary[k] for k in ("samples", "cpu_pct", "ram_ws_mib", "gpu_pct", "vram_game_mib", "background")}))

if __name__ == "__main__":
    main()
