#!/usr/bin/env python3
"""Run Fabric 1.21.11 with the Vesper HUD companion mod on THIS computer's real GPU, in an isolated
game folder, for in-game verification and benchmarks. Never touches Vesper profiles or accounts:
the game runs offline (singleplayer only) under ~/.cache/vesper-dev/local-game/<setup>.

  py tools/local-game/run_local.py --setup sodium --world "<path to a world folder>" --seconds 90 \
      --prop vesper.render=on --prop vesper.bench.auto=20 --prop vesper.bench.quit=true --label gl-render-on

Setups (mods from resources/catalog.tsv, sha512-verified Modrinth downloads, cached):
  vanilla   Fabric API only (plus the HUD unless --no-hud)
  sodium    the 'core' group (Fabric API, Sodium, Lithium, ...)
  velocity  the groups of the FPS Boost preset without shaders or distant terrain
The world folder is COPIED in (the original is never opened by the game).
Prints the end of latest.log, Vesper lines, vesper-render.json and new benchmark rows.
"""
import argparse, csv, hashlib, json, os, re, shutil, stat, subprocess, sys, time, urllib.request
from functools import lru_cache
from pathlib import Path
from contextlib import contextmanager

HERE = Path(__file__).resolve().parent
BASE = HERE.parent.parent                      # source/1.9
CACHE = Path(os.environ.get("VESPER_DEV_CACHE", Path.home() / ".cache" / "vesper-dev"))
HUD_CACHE = CACHE / "hud-1.21.11"              # filled by tools/build-hud.sh
def _engine(name, default):
    """Read a constant from src/Engine.java so the runner uses what the launcher uses."""
    m = re.search(name + r'="([^"]+)"', (BASE / "src" / "Engine.java").read_text(encoding="utf-8"))
    return m.group(1) if m else default
MC, LOADER = _engine("MC", "1.21.11"), _engine("LOADER", "0.20.1")

def pinned_java():
    """Re-extract from the verified archive so an old cache cannot silently select another JRE."""
    import tempfile, zipfile
    source = (BASE / "windows/main.go").read_text(encoding="utf-8")
    url, digest = re.search(r'var java = component\{"Java", "[^"]+", "([^"]+)", "([a-f0-9]{64})"', source).groups()
    folder = CACHE / "java21"
    folder.mkdir(parents=True, exist_ok=True)
    archive = folder / url.split("/")[-1]
    if not archive.exists():
        get(url, archive, digest, "sha256")
    if not archive.exists():
        sys.exit(f"Cache {url} at {archive} before running offline checks")
    with archive.open("rb") as stream:
        if hashlib.sha256(stream.read()).hexdigest() != digest:
            sys.exit(f"Java archive SHA-256 mismatch: {archive}")
        stream.seek(0)
        with zipfile.ZipFile(stream) as package:
            home = tempfile.TemporaryDirectory(dir=folder)
            package.extractall(home.name)
    return home, str(Path(home.name) / archive.stem / "bin/java.exe")


@lru_cache(maxsize=1)
def runtime():
    override = os.environ.get("VESPER_TEST_JAVA")
    home, exe = (None, override) if override else pinned_java()
    try:
        probe = subprocess.run([exe, "-version"], capture_output=True, text=True, timeout=15, check=True)
    except (OSError, subprocess.SubprocessError) as exc:
        sys.exit(f"Cannot verify game Java: {exc}")
    match = re.search(r'version "([^"]+)"', probe.stderr + probe.stdout)
    version = match.group(1) if match else "unknown"
    if version.split(".")[0] not in ("21", "25") or (not override and version != "21.0.13.1"):
        sys.exit(f"Unexpected game Java: {version}")
    if version.startswith("25."):
        print("Warning: LWJGL 3.3.3 does not recognize Java 25 JNI. Startup may crash.")
    return exe, version, home  # keep the extracted JRE alive until process exit


def game_java():
    return runtime()[0]


def java_feature():
    return int(runtime()[1].split(".")[0])


# Setups mirror the launcher's preset logic (Engine.chosen): groups = profile extras + core + OS group
# (+ qol for "FPS + QoL"); "fps-defaults" adds PerformanceChoices.FPS_MODS; catalog dependencies are added.
OS = ["os-windows"]
SETUPS = {
    "vanilla":  {"slugs": ["fabric-api"]},                                   # Fabric API (+ HUD unless --no-hud)
    "sodium":   {"groups": ["core"]},
    # New "FPS Boost" profile as the launcher creates it: extras fps-defaults,krypton (+ reload).
    "fps-boost": {"groups": ["core", "krypton", "reload"] + OS, "fps_defaults": True},
    # New "FPS + QoL" profile: the same plus the qol group.
    "fps-qol":  {"groups": ["core", "krypton", "reload", "qol"] + OS, "fps_defaults": True},
    # Sondrel's real Velocity profile extras (essential left out: it needs an online account).
    "velocity": {"groups": ["core", "threadtweak", "iris", "oneclient", "maps", "c2me-fabric", "fast-ip-ping", "fadeless",
                            "reload", "extra-render", "krypton", "fullbright"] + OS},
    # Velocity plus distant terrain (Voxy); pass the adaptive terrain switches with --prop.
    "far":      {"groups": ["core", "threadtweak", "iris", "oneclient", "maps", "c2me-fabric", "fast-ip-ping", "fadeless",
                            "reload", "extra-render", "krypton", "fullbright", "terrain", "voxy-extra"] + OS},
    # Every standard group (no experimental, alternatives, other-OS or account-bound groups).
    "full":     {"groups": ["core", "krypton", "reload", "qol", "oneclient", "extra-render", "threadtweak", "c2me-fabric",
                            "fast-ip-ping", "fadeless", "optional-performance", "perf-visual", "perf-loading", "perf-dep",
                            "perf-audio", "maps", "zoom", "fullbright"] + OS, "fps_defaults": True},
}

def fps_mods():
    src = (BASE / "src" / "PerformanceChoices.java").read_text(encoding="utf-8")
    m = re.search(r"FPS_MODS=Set\.of\((.*?)\);", src, re.S)
    return set(re.findall(r'"([^"]+)"', m.group(1))) if m else set()

LOCK = CACHE / "local-game" / ".run.lock"
RESULTS = CACHE / "local-game" / "results"

def test_javas():
    """PIDs of Java processes whose command line points into the isolated test folder (never anything else)."""
    marker = str(CACHE).replace("/", "\\").lower()  # classpath lives in the dev cache; plus the test user name below
    ps = ("Get-CimInstance Win32_Process -Filter \"Name='java.exe' or Name='javaw.exe'\" | "
          "ForEach-Object { \"$($_.ProcessId)`t$($_.CommandLine)\" }")
    try:
        r = subprocess.run(["powershell", "-NoProfile", "-Command", ps], capture_output=True, text=True, timeout=60)
        if r.returncode: raise OSError(r.stderr[:200])
        out = r.stdout
    except Exception as e:
        return None  # unknown: callers must treat this as "maybe running" (fail closed)
    pids = []
    for line in out.splitlines():
        pid, _, cmd = line.partition("\t")
        if pid.strip().isdigit() and ("-dvesper.local.fixture=true" in cmd.lower() or
                (marker in cmd.lower().replace("/", "\\") and "vesperlocaltest" in cmd.lower())):
            pids.append(int(pid))
    return pids

def ensure_no_test_instance(wait=900):
    """Wait until no TEST instance runs (another session may be benchmarking). Never kills a process this
    runner did not start: if one is still there after `wait` seconds, refuse to launch."""
    end = time.time() + wait
    while time.time() < end:
        if test_javas() == []:  # None (could not check) counts as busy
            return
        time.sleep(5)
    raise SystemExit("Another test instance is still running; not launching a second one (GPU busy).")

GPU_LOCK = CACHE / "local-game" / ".gpu.lock"
_lock_handle = None

def legacy_holder(pid, written_ns):
    """CIM creation time is in microseconds. Fail closed if Windows cannot identify a live process."""
    if pid <= 0:
        return False
    ps = (f'$ErrorActionPreference="Stop"; Get-CimInstance Win32_Process -Filter "ProcessId={pid}" | '
          'ForEach-Object { '
          '"$($_.CreationDate.ToUniversalTime().ToFileTimeUtc())`t$($_.CommandLine)" }')
    result = subprocess.run(["powershell", "-NoProfile", "-Command", ps],
                            capture_output=True, text=True, timeout=20, check=True)
    if not result.stdout.strip():
        return False
    ticks, cmd = result.stdout.split("\t", 1)
    started_ns = (int(ticks) - 116444736000000000) * 100
    return started_ns <= written_ns and (not cmd.strip() or bool(re.search(
        r'(?i)(?:^|[\\/"\s])run_local\.py(?=["\s]|$)', cmd)))


def take_lock(wait=1800):
    """Shared GPU lock for every session: an OS byte-range lock on local-game/.gpu.lock (msvcrt), held for the whole
    run and released by Windows if the process dies, so there is no stale-lock takeover race. While a runner from
    before this change may still hold the legacy PID file (.run.lock), wait for it too."""
    global _lock_handle
    import msvcrt
    refuse_links(GPU_LOCK)  # LOCK is next to it and only ever created anew
    GPU_LOCK.parent.mkdir(parents=True, exist_ok=True)
    end = time.time() + wait
    f = open(GPU_LOCK, "a+b")
    while True:
        try:
            f.seek(0); msvcrt.locking(f.fileno(), msvcrt.LK_NBLCK, 1)
            break
        except OSError:
            if time.time() > end: f.close(); raise SystemExit("GPU lock busy for too long; skipping this run.")
            time.sleep(0.5)  # poll fast: a waiting runner must win against a batch that relaunches right after releasing
    # Older runners (other worktrees) only know the legacy PID file .run.lock: wait for its holder, then hold it too,
    # so they wait for us. Created with O_EXCL; a dead holder's file is replaced only while we hold the OS lock.
    while True:
        try:
            fd = os.open(LOCK, os.O_CREAT | os.O_EXCL | os.O_WRONLY)
            os.write(fd, str(os.getpid()).encode()); os.close(fd)
            break
        except FileExistsError:
            try:
                with LOCK.open() as owner:
                    snapshot = os.fstat(owner.fileno())
                    raw = owner.read().strip()
                    # Allow an older runner time to write its PID after exclusive creation.
                    if not raw and 0 <= time.time_ns() - snapshot.st_mtime_ns < 2_000_000_000:
                        if time.time() >= end:
                            f.close()
                            raise SystemExit("Legacy GPU lock is still being initialized.")
                        time.sleep(0.1)
                        continue
                    old = int(raw or "0")
                alive = legacy_holder(old, snapshot.st_mtime_ns)
                current = LOCK.stat()
                if not os.path.samestat(snapshot, current) or current.st_mtime_ns != snapshot.st_mtime_ns:
                    continue
            except FileNotFoundError:
                continue
            except Exception:
                old, alive = 0, True
            if not alive:
                LOCK.unlink(missing_ok=True); continue
            if time.time() > end:
                f.seek(0); msvcrt.locking(f.fileno(), msvcrt.LK_UNLCK, 1); f.close()
                raise SystemExit(f"Legacy GPU lock held by PID {old} for too long; skipping this run.")
            time.sleep(5)
    _lock_handle = f

def release_lock():
    global _lock_handle
    if _lock_handle is None: return
    import msvcrt
    try:
        if LOCK.read_text().strip() == str(os.getpid()): LOCK.unlink()
    except OSError: pass
    try: _lock_handle.seek(0); msvcrt.locking(_lock_handle.fileno(), msvcrt.LK_UNLCK, 1)
    except OSError: pass
    _lock_handle.close(); _lock_handle = None

PERF_OPTIONS = {  # identical for every run, re-applied before each launch; maximum-performance testing
    "maxFps": "260", "enableVsync": "false", "inactivityFpsLimit": '"minimized"', "pauseOnLostFocus": "false",
    "renderDistance": "12", "simulationDistance": "8", "fullscreen": "false", "overrideWidth": "1600",
    "overrideHeight": "900", "onboardAccessibility": "false", "narrator": "0", "graphicsMode": "1",
    "particles": "0", "entityDistanceScaling": "1.0", "fov": "70", "guiScale": "0", "biomeBlendRadius": "2",
}

def apply_options(path, distance=12, overrides=None):
    options = dict(PERF_OPTIONS, renderDistance=str(distance))
    options.update(overrides or {})
    lines = path.read_text(encoding="utf-8").splitlines() if path.exists() else []
    seen, out = set(), []
    for line in lines:
        k = line.split(":", 1)[0]
        if k in options:
            out.append(f"{k}:{options[k]}"); seen.add(k)
        else:
            out.append(line)
    out += [f"{k}:{v}" for k, v in options.items() if k not in seen]
    path.write_text("\n".join(out) + "\n", encoding="utf-8")

CAPS = (20, 30, 60, 75, 90, 100, 120, 144, 165, 180, 200, 240)

def validity(header, row):
    """Reasons a benchmark row cannot be trusted (empty list = valid)."""
    if not row:
        return ["no benchmark row written"]
    d = dict(zip(header.split(","), row.split(",")))
    def f(k):
        try: return float(d.get(k, "") or "nan")
        except ValueError: return float("nan")
    avg, med, low01, spread = f("average_fps"), f("median_fps"), f("low_0_1_percent"), f("frame_time_spread_ms")
    if not header.startswith("time,average_fps"):
        return ["benchmark CSV has no valid header (cannot read the row)"]
    if any(v != v for v in (avg, f("low_1_percent"), low01)):
        return ["required metric missing or not a number"]
    bad = []
    if "gamemode" in header.split(",") and not re.search(r",creative,false,false$", row):
        bad.append("missing dry creative confirmation or player died")
    low1 = f("low_1_percent")
    # Throttling (inactivity limit, unfocused/minimized window) runs for seconds at 10-30 FPS, so it reaches the 1% low.
    # The "fly" path is a chunk-loading measurement: a handful of >32 ms loading hitches (Voxy LOD ingest, chunk builds)
    # pull only the 0.1% low under 31 FPS, and that is the result, not a throttle. Spin/free keep the strict 0.1% rule.
    fly = d.get("path", "").strip() == "fly"
    if med == med and med > 90 and (low1 <= 31 if fly else low01 == low01 and low01 <= 31):
        which = f"1% low {low1:.0f}" if fly else f"0.1% low {low01:.0f}"
        bad.append(f"inactivity/background throttle signature ({which} FPS vs median {med:.0f})")
    if avg == avg and med == med and med > 0 and avg < 0.7 * med:
        bad.append(f"average {avg:.0f} far below median {med:.0f}: throttled or stalled part of the run")
    if med == med and spread == spread and spread < 0.3 and any(abs(med - c) <= c * 0.02 for c in CAPS):
        bad.append(f"frame rate pinned at a cap ({med:.0f} FPS)")
    return bad

def archive(run, label, setup, start, rows, status):
    stamp = time.strftime("%Y%m%d-%H%M%S", time.localtime(start))
    dest = RESULTS / f"{stamp}-{setup}-{label or 'run'}"
    refuse_links(dest, inside=True)
    dest.mkdir(parents=True, exist_ok=True)
    for f in ("local-run.log", "runner.txt", "logs/latest.log", "vesper-render.json", "vesper-render-gui.json", "vesper-startup.json",
              "benchmark-scene.json", "vesper-engine.json", "options.txt", "profile.jfr"):
        src = run / f
        if src.exists() and (src.stat().st_mtime >= start - 1 or f in ("options.txt",)):  # only what this run wrote
            shutil.copy2(src, dest / src.name)
    if (run / "crash-reports").exists():
        for c in (run / "crash-reports").glob("*.txt"):
            if c.stat().st_mtime >= start:
                shutil.copy2(c, dest / c.name)
    for h in run.glob("hs_err_pid*.log"):
        if h.stat().st_mtime >= start:
            shutil.copy2(h, dest / h.name)
    (dest / "benchmark-rows.csv").write_text("\n".join(rows) + ("\n" if rows else ""), encoding="utf-8")
    (dest / "status.txt").write_text(status + "\n", encoding="utf-8")
    return dest

def get(url, dest, digest=None, algo="sha512"):
    dest = Path(dest)
    refuse_links(dest)
    if dest.exists() and dest.stat().st_size and (digest is None or hashlib.new(algo, dest.read_bytes()).hexdigest() == digest):
        return dest
    dest.parent.mkdir(parents=True, exist_ok=True)
    req = urllib.request.Request(url, headers={"User-Agent": "vesper-dev-local-test"})
    with urllib.request.urlopen(req, timeout=120) as r:
        data = r.read()
    if digest and hashlib.new(algo, data).hexdigest() != digest:
        raise SystemExit(f"checksum mismatch for {url}")
    refuse_links(dest)  # again: the download can have taken minutes
    dest.write_bytes(data)
    return dest

def allowed(lib):
    for rule in lib.get("rules", []):
        os_name = rule.get("os", {}).get("name")
        if rule["action"] == "allow" and os_name and os_name != "windows":
            return False
        if rule["action"] == "disallow" and (os_name in (None, "windows")):
            return False
    return True

def check_downloads():
    """Every place a download can go to, before the first one: the two folders with all that is in them, and the single files."""
    refuse_links(CACHE / "libraries", CACHE / "mods", CACHE / "manifest.json", CACHE / f"game-{MC}.json",
                 CACHE / f"fabric-{MC}-{LOADER}.json", CACHE / f"client-{MC}.jar", inside=True)

def classpath():
    check_downloads()
    manifest = json.loads(get("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json", CACHE / "manifest.json").read_text())
    url = next(v["url"] for v in manifest["versions"] if v["id"] == MC)
    game = json.loads(get(url, CACHE / f"game-{MC}.json").read_text())
    fabric = json.loads(get(f"https://meta.fabricmc.net/v2/versions/loader/{MC}/{LOADER}/profile/json",
                            CACHE / f"fabric-{MC}-{LOADER}.json").read_text())
    jars = []
    for lib in fabric["libraries"]:
        g, a, v = lib["name"].split(":")[:3]
        path = f"{g.replace('.', '/')}/{a}/{v}/{a}-{v}.jar"
        jars.append(get(lib.get("url", "https://maven.fabricmc.net/") + path, CACHE / "libraries" / path,
                        lib.get("sha1"), "sha1"))
    fabric_names = {":".join(l["name"].split(":")[:2]) for l in fabric["libraries"]}
    for lib in game["libraries"]:
        if not allowed(lib) or "artifact" not in lib.get("downloads", {}):
            continue
        name = lib["name"].split(":")
        if ":".join(name[:2]) in fabric_names and len(name) == 3:
            continue  # Fabric ships its own ASM etc.
        art = lib["downloads"]["artifact"]
        jars.append(get(art["url"], CACHE / "libraries" / art["path"], art["sha1"], "sha1"))
    client = get(game["downloads"]["client"]["url"], CACHE / f"client-{MC}.jar", game["downloads"]["client"]["sha1"], "sha1")
    return jars + [client], fabric["mainClass"]

def mods(spec, exclude=(), *, hud=True):
    """spec: {"groups": [...], "slugs": [...], "fps_defaults": bool} (catalog names or Modrinth ids for slugs)."""
    check_downloads()
    rows = [r.split("\t") for r in (BASE / "resources" / "catalog.tsv").read_text(encoding="utf-8").splitlines() if r.strip()]
    byid = {r[2]: r for r in rows}
    groups, names = set(spec.get("groups", [])), set(spec.get("slugs", [])) | set(spec.get("mods", []))
    if spec.get("fps_defaults"): names |= fps_mods()
    if hud:
        groups.discard("reload")  # HUD supplies loading progress, including matrix line-ups.
    picked = {r[2] for r in rows if r[0] in groups or r[1] in names or r[2] in names}
    todo = list(picked)
    while todo:  # dependencies, as the launcher and boot.py resolve them
        r = byid.get(todo.pop())
        for dep in (r[6].split(",") if r and len(r) > 6 and r[6] else []):
            if dep in byid and dep not in picked:
                picked.add(dep); todo.append(dep)
    picked -= {r[2] for r in rows if r[1] in exclude or r[2] in exclude or r[3] in exclude}
    return [get(byid[s][5], CACHE / "mods" / byid[s][3], byid[s][4]) for s in sorted(picked) if s in byid]

def tuning_args(mode, memory_gb, java_feature=21):
    """The JVM flags real players get: the launcher's own Tuning.jvm(memoryGb, javaFeature, mode), compiled into the
    dev cache and asked directly, so benchmark rows match the launcher and never drift from it."""
    out = CACHE / "tuning"
    src = BASE / "src" / "Tuning.java"
    stamp = out / "TuningArgs.class"
    if not stamp.exists() or stamp.stat().st_mtime < src.stat().st_mtime:
        out.mkdir(parents=True, exist_ok=True)
        (out / "TuningArgs.java").write_text(
            "class TuningArgs{public static void main(String[] a){for(String s:Tuning.jvm(Integer.parseInt(a[0]),"
            "Integer.parseInt(a[1]),a[2]))System.out.println(s);}}", encoding="utf-8")
        r = subprocess.run(["javac", "--release", "21", "-proc:none", "-nowarn", "-encoding", "UTF-8", "-cp", f"{CACHE / 'vendor'}/*",
                            "-sourcepath", str(BASE / "src"), "-d", str(out), str(out / "TuningArgs.java")], capture_output=True, text=True)
        if r.returncode: sys.exit("Could not compile Tuning.java for --collector: " + r.stderr[:800])
    r = subprocess.run(["java", "-cp", os.pathsep.join([str(out), f"{CACHE / 'vendor'}/*"]), "TuningArgs", str(memory_gb),
                        str(java_feature), mode], capture_output=True, text=True, timeout=60)
    if r.returncode: sys.exit("Tuning.jvm failed: " + r.stderr[:800])
    return [l.strip() for l in r.stdout.splitlines() if l.strip()]

def repair_csv(bench):
    """A benchmark CSV whose first line is not the header (left by an older runner's restore bug) would make every new
    row unreadable: put the game's own header back (taken from Benchmark.java) and keep the data rows."""
    if not bench.exists(): return
    with bench.open(encoding="utf-8", newline="") as stream:
        lines = list(csv.reader(stream))
    if lines and lines[0][-4:] == ["spawnInWater", "gamemode", "startInWater", "died"]: return
    src = (BASE / "hud" / "src" / "vesper" / "hud" / "Benchmark.java").read_text(encoding="utf-8")
    m = re.search(r'String header="(time,[^"]*)"\s*\+"([^"]*)"\s*\+"([^"]*)"', src)
    if not m: return
    header = "".join(m.groups())
    with bench.open("w", encoding="utf-8", newline="") as stream:
        writer = csv.writer(stream, lineterminator="\n")
        writer.writerow(header.split(","))
        for row in lines:
            if not row or row[0] == "time": continue
            # Mixed files can contain current rows under an old or missing header.
            if len(row) == 29 and row[-3] in ("creative", "other"):
                mode, spawn, died = row[-3:]
                row[-3:] = [spawn, mode, "", died]
            writer.writerow(row)
    print("Repaired benchmark CSV header in", bench)

def crash_doctor(run, start, dest):
    """Diagnose a failed run with the launcher's own CrashDoctor (src/CrashDoctor.java), so the runner and the
    launcher agree. Writes diagnosis.json into the results folder and returns the findings (or [])."""
    src = BASE / "src" / "CrashDoctor.java"
    out = CACHE / "crashdoctor"
    vendor = CACHE / "vendor"
    if not src.exists(): return []
    stamp = out / "CrashDoctor.class"
    if not stamp.exists() or stamp.stat().st_mtime < src.stat().st_mtime:
        out.mkdir(parents=True, exist_ok=True)
        r = subprocess.run(["javac", "--release", "21", "-proc:none", "-nowarn", "-encoding", "UTF-8",
                            "-cp", f"{vendor}/*", "-d", str(out), str(src)], capture_output=True, text=True)
        if r.returncode: print("CrashDoctor did not compile:", r.stderr[:500]); return []
    files = [run / "local-run.log"]
    files += [c for c in (run / "crash-reports").glob("*.txt") if c.stat().st_mtime >= start] if (run / "crash-reports").exists() else []
    files += [h for h in run.glob("hs_err_pid*.log") if h.stat().st_mtime >= start]
    r = subprocess.run(["java", "-cp", os.pathsep.join([str(out), f"{vendor}/*"]), "CrashDoctor", *map(str, files)],
                       capture_output=True, text=True, timeout=120)
    try: findings = json.loads(r.stdout or "[]")
    except ValueError: findings = []
    (dest / "diagnosis.json").write_text(json.dumps(findings, indent=1), encoding="utf-8")
    for f in findings:
        print(f"DIAGNOSIS {f.get('cause')}: {f.get('summary')}")
        for x in f.get("fixes", []): print(f"   fix {x.get('action')} {x.get('target', '')} {x.get('detail', '')} (risk {x.get('risk')})")
    return findings

def mod_jars(run):
    """Fabric mod id -> jar file names (outer jars, jar-in-jar included) installed in this test game folder."""
    import zipfile
    ids = {}
    import io
    def walk(z, jar_name, depth=0):
        try:
            mid = json.loads(z.read("fabric.mod.json").decode("utf-8", "replace"), strict=False)["id"]
            if jar_name not in ids.setdefault(mid, []): ids[mid].append(jar_name)
        except Exception: pass
        if depth < 2:  # jar-in-jar (e.g. xaerolib inside Xaero's Minimap) maps to the outer jar
            for n in z.namelist():
                if n.startswith("META-INF/jars/") and n.endswith(".jar"):
                    try: walk(zipfile.ZipFile(io.BytesIO(z.read(n))), jar_name, depth + 1)
                    except Exception: pass
    for j in sorted((run / "mods").glob("*.jar")):
        try:
            with zipfile.ZipFile(j) as z: walk(z, j.name)
        except Exception: pass
    return ids

def repair_plan(findings, run):
    """The safest automatic fix for an isolated TEST folder: turn one named mod off. Returns (fix key, jar) or None.
    Loader/Java problems are fixed in the runner itself, never by changing anything outside the dev cache."""
    jars = mod_jars(run)
    for f in findings:
        for x in f.get("fixes", []):
            if x.get("action") in ("DISABLE_MOD", "REMOVE_MOD", "REPLACE_MOD"):
                mid = (x.get("target") or "").split(" ")[0]
                found = [j for j in jars.get(mid, []) if j != "Vesper-HUD.jar"]
                if found:
                    return f"{f.get('cause')}:{mid}", found
    return None


def main():
    # A development-only machine (Sondrel 2026-12-17: the desktop develops, the laptop benchmarks) carries this marker;
    # the runner then refuses to launch the game. Remove the file only with Sondrel's permission for that run.
    stop = CACHE / "local-game" / "NO-BENCHMARKS"
    if stop.exists():
        sys.exit(f"refusing to launch Minecraft: {stop} marks this machine development-only (benchmarks run on the laptop)")
    ap = argparse.ArgumentParser()
    ap.add_argument("--setup", choices=SETUPS, default="sodium", help="named setup (game folder local-game/<setup>)")
    ap.add_argument("--setup-file", help='JSON {"name": "...", "groups": [...], "mods": [...], "fps_defaults": false} (mods: catalog names or Modrinth ids); overrides --setup')
    ap.add_argument("--make-world", type=int, metavar="SEED",
                    help="create a normal fixed-seed world client-side, play the spin path once to generate chunks, and save it as "
                         "local-game/worlds/seed-SEED (suffix -rd32 with --cpu-scene, then pass that folder as --world); identical start state for every run")
    ap.add_argument("--collector", choices=["balanced", "low-latency", "plain", "legacy"], default="balanced",
                    help="JVM flags from the launcher's Tuning.jvm (default balanced, what players get); legacy = old -Xmx + G1")
    ap.add_argument("--jvm-arg", action="append", default=[], help="extra raw JVM flag, appended after the collector flags (repeatable)")
    ap.add_argument("--sample-out", type=Path, help="resource sampler output prefix (matrix runs)")
    ap.add_argument("--lock-wait", type=int, default=1800, help="seconds to wait for the shared GPU lock (default 1800)")
    ap.add_argument("--repair", type=int, default=0, help="after a diagnosed crash, turn off the named mod in the TEST folder and retry, up to N times")
    ap.add_argument("--quickplay", action="store_true", help="join with --quickPlaySingleplayer instead of from the title screen")
    ap.add_argument("--list-mods", action="store_true", help="print the setup's mod files and exit (no game)")
    ap.add_argument("--cpu-scene", action="store_true", help="RD32, generated normal world and passive Sodium timer")
    ap.add_argument("--world", help="world folder to copy in (e.g. a profile's saves/New World)")
    ap.add_argument("--hud", default=str(BASE / "build" / "vesper-hud.jar"))
    ap.add_argument("--no-hud", action="store_true")
    ap.add_argument("--mod-jar", action="append", default=[], help="extra local mod jar to add for this run (repeatable), e.g. build/vesper-engine.jar")
    ap.add_argument("--prop", action="append", default=[], help="system property key=value (repeatable)")
    ap.add_argument("--label", default="")
    ap.add_argument("--seconds", type=int, default=120, help="hard stop after this many seconds")
    ap.add_argument("--xmx", default="4G")
    ap.add_argument("--jfr", action="store_true", help="record a Java Flight Recorder profile (saved with the results)")
    ap.add_argument("--freeze", type=int, default=90, help="stop if the game log has not grown for this many seconds")
    ap.add_argument("--exclude", action="append", default=None,
                    help="catalog slug to leave out (repeatable). Default: dynamic-fps, which throttles unfocused windows")
    # "--jvm-arg -XX:Foo" would be read as an unknown option by argparse: join such pairs as "--jvm-arg=-XX:Foo".
    argv, i = [], 0
    while i < len(sys.argv) - 1:
        if sys.argv[i + 1] == "--jvm-arg" and i + 2 < len(sys.argv):
            argv.append("--jvm-arg=" + sys.argv[i + 2]); i += 2
        else:
            argv.append(sys.argv[i + 1]); i += 1
    ap.add_argument("--option", action="append", default=[], metavar="KEY=VALUE",
                    help="override a fixed test options.txt setting for this run")
    ap.add_argument("--fixture", choices=("combat", "multiplayer"))
    a = ap.parse_args(argv)
    if a.fixture and (a.world or a.make_world is not None or a.no_hud or a.quickplay or a.cpu_scene):
        ap.error("dedicated fixture requires isolated HUD client without save arguments")
    a.overrides = {}
    for option in a.option:
        key, _, value = option.partition("=")
        if key not in PERF_OPTIONS or not value or len(value.splitlines()) != 1 or "\n" in value or "\r" in value:
            ap.error("expected a fixed test option KEY=VALUE")
        if a.cpu_scene and key == "renderDistance" and value != "32":
            ap.error("--cpu-scene requires renderDistance=32")
        a.overrides[key] = value
    if a.cpu_scene and a.make_world is None and (
            a.no_hud or not a.world or not (Path(a.world) / "vesper-normal-world-rd32").is_file()):
        ap.error("--cpu-scene requires HUD and a template made with --cpu-scene --make-world SEED")
    if not a.fixture and not a.world and a.make_world is None and any(x.startswith("vesper.bench.auto=") for x in a.prop):
        ap.error("vesper.bench.auto requires --world or --make-world for isolated creative setup")

    spec = SETUPS[a.setup]
    if a.setup_file:
        spec = json.loads(Path(a.setup_file).read_text(encoding="utf-8"))
        a.setup = re.sub(r"[^a-z0-9-]+", "-", spec.get("name", "custom").lower()).strip("-") or "custom"
    exclude = a.exclude if a.exclude is not None else ["dynamic-fps"]
    if not a.no_hud and "reload" in spec.get("groups", []):
        label = re.search(r'LABEL\s*=\s*"([^"]+)"', (BASE / "src/ReleaseUpdates.java").read_text(encoding="utf-8"))[1]
        a.prop = [f"vesper.clientVersion={label}", f"vesper.gameVersion={MC}", "vesper.loading=true", *a.prop]
    if a.list_mods:
        for m in mods(spec, exclude, hud=not a.no_hud): print(m.name)
        return 0
    tried, quarantined = set(), []
    for attempt in range(a.repair + 1):
        rc, findings, run = run_once(a, spec, exclude)
        if rc != 1 or attempt == a.repair: break
        plan = repair_plan(findings, run)
        if not plan or plan[0] in tried:
            print("REPAIR: no new safe fix for the test folder; stopping." if findings else "REPAIR: nothing diagnosed; stopping.")
            break
        tried.add(plan[0]); exclude = exclude + plan[1]; quarantined += plan[1]
        print(f"REPAIR: turning off {', '.join(plan[1])} in the test folder ({plan[0]}) and retrying ({attempt + 1}/{a.repair})")
    if quarantined:
        q = run / "quarantine.json"
        old = json.loads(q.read_text(encoding="utf-8")) if q.exists() else []
        q.write_text(json.dumps(sorted(set(old) | set(quarantined)), indent=1), encoding="utf-8")
        print("Quarantined for this setup (recorded in", q, "):", ", ".join(quarantined))
    return rc

def run_once(a, spec, exclude):
    """Take the shared lock FIRST: preparing the folder deletes and copies mod jars, which must never happen while
    another run (same setup folder) is still playing."""
    take_lock(a.lock_wait)
    try:
        ensure_no_test_instance()  # an orphaned test game from a dead runner must not have its folder changed
        return _run_locked(a, spec, exclude)
    finally:
        release_lock()

def preset_props(setup, props):
    if setup in ("fps-boost", "fps-boost-preset") and not any(p.startswith("vesper.preset=") for p in props):
        return [*props, "vesper.preset=fps-boost"]
    return props


def linked(path):
    """A symbolic link, a junction (any reparse point), or a file that has a second name elsewhere."""
    try: s = os.lstat(path)
    except FileNotFoundError: return False
    return (stat.S_ISLNK(s.st_mode) or bool(getattr(s, "st_file_attributes", 0) & stat.FILE_ATTRIBUTE_REPARSE_POINT)
            or stat.S_ISREG(s.st_mode) and s.st_nlink > 1)


def first_link(folder):
    """The first link in a folder, itself included, or None. No link is followed. What cannot be read raises OSError."""
    todo = [str(folder)]
    while todo:
        path = todo.pop()
        if linked(path): return path
        if os.path.isdir(path):
            with os.scandir(path) as entries: todo += [e.path for e in entries]
    return None


def link_above(path):
    """The first link among a path and the folders above it, up to the user's own folder (or the drive, if it is not in there), or None."""
    path = Path(os.path.abspath(path))
    for place in (path, *path.parents):
        if place == Path.home(): break
        if linked(place): return place
    return None


def refuse_links(*places, inside=False):
    """For places that are about to be written to: a link would lead the writing somewhere else, maybe into a real profile. A place that is not
    there yet is fine. inside: nothing below them may be a link either."""
    for place in places:
        link = link_above(place) or (first_link(place) if inside else None)
        if link: raise SystemExit(f"Stopped before writing to {place}: {link} is a link, which could lead to other files")


def install_timer(run, cp):
    """Test-only Fabric mixin. Both arms time exactly the same Sodium call."""
    import tempfile, zipfile
    source = Path(__file__).with_name("TraversalTimer.java")
    with tempfile.TemporaryDirectory(dir=run) as tmp:
        jars = [str(j) for j in cp if "mixin" in Path(j).name] + [str(run / "mods/Vesper-HUD.jar")]
        java = game_java()
        compiler = Path(shutil.which(java) or java).with_name("javac.exe" if os.name == "nt" else "javac")
        if not compiler.is_file():  # The cached Zulu runtime can be a JRE.
            compiler = shutil.which("javac")
            if not compiler:
                sys.exit("--cpu-scene needs javac 21+ on PATH (install a JDK)")
        subprocess.run([str(compiler), "-proc:none", "--release", "21", "-cp", os.pathsep.join(jars),
                        "-d", tmp, str(source)], check=True)
        with zipfile.ZipFile(run / "mods/vesper-bench-timer.jar", "w") as jar:
            jar.writestr("fabric.mod.json", json.dumps(dict(schemaVersion=1, id="vesper_bench_timer",
                         version="1.0.0", environment="client", mixins=["timer.mixins.json"])))
            jar.writestr("timer.mixins.json", json.dumps(dict(package="vesper.benchtimer",
                         compatibilityLevel="JAVA_21", client=["TraversalTimer"])))
            for path in Path(tmp).rglob("*.class"):
                jar.write(path, path.relative_to(tmp))


@contextmanager
def sample_game(a, server=None):
    if not a.sample_out:
        yield
        return
    script = Path(__file__).resolve().parents[1] / "bench-matrix" / "sampler.py"
    started = time.monotonic()
    sampler = subprocess.Popen([sys.executable, str(script), "--out", str(a.sample_out),
                                "--wait", "600", "--max", str(a.seconds + 60), "--skip", "25"] +
                               (["--fixture-pid", str(server.server.pid)] if server else []),
                               stdout=subprocess.DEVNULL)
    try:
        yield
    finally:
        try:
            # Before the skip interval ends there can be no usable samples.
            sampler.wait(2 if time.monotonic() - started < 25 else 15)
        except subprocess.TimeoutExpired:
            sampler.kill()
            sampler.wait()


def world_template(a):
    return CACHE / "local-game" / "worlds" / (f"seed-{a.make_world}" + ("-rd32" if a.cpu_scene else ""))


def check_places(a, run):
    """Everything a run writes to, before its first change. The game writes into its folder too, so nothing in there may be a link."""
    check_downloads()
    refuse_links(run, CACHE / "tuning", CACHE / "crashdoctor", inside=True)
    refuse_links(RESULTS)  # archive() makes a new folder in it and checks that one
    if a.make_world is not None:
        template = world_template(a)
        refuse_links(template, template.with_name(template.name + ".new"), inside=True)
    if a.sample_out: refuse_links(a.sample_out)


def _run_locked(a, spec, exclude):
    run = CACHE / "local-game" / a.setup
    check_places(a, run)
    (run / "mods").mkdir(parents=True, exist_ok=True)
    for old in (run / "mods").glob("*.jar"):
        old.unlink()
    for m in mods(spec, exclude, hud=not a.no_hud):
        # The launcher swaps Osmium's development jar (Yarn names in its mixins) for its remapped copy at launch
        # (RenderCompatibility, resources/optis-intermediary.jar); do the same so tests match what players run.
        fixed = BASE / "resources" / "optis-intermediary.jar"
        shutil.copy2(fixed if m.name == "osmium-1.0.0.jar" and fixed.exists() else m, run / "mods" / m.name)
    if not a.no_hud:
        shutil.copy2(a.hud, run / "mods" / "Vesper-HUD.jar")
    for extra in a.mod_jar:  # e.g. the standalone Vesper Engine; the folder is emptied before every run, so nothing carries over
        src = Path(extra)
        if not src.is_file() or src.suffix != ".jar": raise SystemExit(f"--mod-jar: not a jar: {extra}")
        shutil.copy2(src, run / "mods" / src.name)
    world = None
    if a.make_world is not None:
        if a.quickplay or a.no_hud: raise SystemExit("--make-world needs the HUD and the title-screen join (no --quickplay/--no-hud).")
        have = {x.split("=", 1)[0] for x in a.prop}
        a.prop = list(a.prop) + [x for x in ("vesper.bench.auto=40", "vesper.bench.length=60", "vesper.bench.path=spin",
                                              "vesper.bench.quit=true") if x.split("=", 1)[0] not in have]
        world = f"vesper-bench-{a.make_world}"
        dest = run / "saves" / world
        if dest.exists(): shutil.rmtree(dest)
        a.prop = list(a.prop) + [f"vesper.bench.create={a.make_world}"]
    elif a.world:
        link = first_link(a.world)  # copytree would follow it and copy files from outside the world
        if link: raise SystemExit(f"--world: not copied, there is a link in it: {link}")
        world = "vesper-local-test"
        dest = run / "saves" / world
        if dest.exists():
            shutil.rmtree(dest)
        shutil.copytree(a.world, dest, ignore=shutil.ignore_patterns("session.lock"))
    (run / "assets" / "indexes").mkdir(parents=True, exist_ok=True)
    (run / "assets" / "indexes" / "local.json").write_text('{"objects":{}}')
    apply_options(run / "options.txt", 32 if a.cpu_scene else 12, a.overrides)  # same settings every run; no throttling when unfocused/idle
    # Per-run reports: delete the last run's copy so a run whose engine never wrote one archives nothing (not a stale file).
    for f in ("benchmark-scene.json", "vesper-render.json", "vesper-engine.json"):
        (run / f).unlink(missing_ok=True)
    cp, main_class = classpath()
    if a.cpu_scene and a.make_world is None:
        install_timer(run, cp)
        a.prop = [*a.prop, "vesper.bench.timer=true"]
    if not a.no_hud:
        a.prop = preset_props(a.setup, a.prop)
    props = [f"-D{p}" for p in a.prop] + ([f"-Dvesper.bench.label={a.label}"] if a.label else [])
    (run / "profile.jfr").unlink(missing_ok=True)
    if world and any(p.startswith("vesper.bench.auto=") for p in a.prop):
        props.append(f"-Dvesper.bench.testSave={world}")
    if world and not a.quickplay:  # join from the title screen like a player (quick-play crashes Xaero's lib)
        props.append(f"-Dvesper.bench.join={world}")
    if a.jfr:
        props.append("-XX:StartFlightRecording=settings=profile,filename=profile.jfr,dumponexit=true")
    gb = int(re.sub(r"[^0-9]", "", a.xmx) or 4) if a.xmx.upper().endswith("G") else 4
    jvm = ([f"-Xmx{a.xmx}", "-XX:+UseG1GC"] if a.collector == "legacy" else
           tuning_args({"plain": "plain", "balanced": "balanced", "low-latency": "low-latency"}[a.collector], gb, java_feature()))
    jvm += a.jvm_arg
    print(f"Game Java {runtime()[1]} ({game_java()})")
    (run / "runner.txt").write_text(f"collector={a.collector}\njvm={' '.join(jvm)}\njava={game_java()}\njavaVersion={runtime()[1]}\nloader={LOADER}\n", encoding="utf-8")
    cmd = [game_java(), *jvm, *props, "-cp", os.pathsep.join(str(j) for j in cp), main_class,
           "--username", "VesperLocalTest", "--accessToken", "0", "--version", MC, "--gameDir", ".",
           "--assetsDir", "assets", "--assetIndex", "local", "--width", "1600", "--height", "900"]
    if world and a.quickplay:
        cmd += ["--quickPlaySingleplayer", world]
    bench = run / "vesper-benchmarks.csv"
    repair_csv(bench)
    before = bench.read_text(encoding="utf-8").splitlines() if bench.exists() else []
    print(f"Running {a.setup} ({len(list((run / 'mods').glob('*.jar')))} mods) in {run}", flush=True)
    status = "unknown"
    ensure_no_test_instance()
    import fixture
    with fixture.dedicated(a.fixture, run, cmd[0]) as server, sample_game(a, server):
        fixture_error = None
        client = fixture.LogTail(run / "local-run.log")
        if server:
            cmd.insert(1, f"-Dvesper.bench.loopback={server.address}")
            cmd.insert(1, f"-Dvesper.bench.fixture={a.fixture}")
            cmd += ["--quickPlayMultiplayer", server.address]
        log = open(run / "local-run.log", "w", encoding="utf-8", errors="replace")
        child = subprocess.Popen(cmd, cwd=run, stdout=log, stderr=subprocess.STDOUT)
        start = time.time(); grew = start; size = 0
        try:
            while child.poll() is None:
                time.sleep(.2 if server else 1)
                if server:
                    fixture_error = fixture.check(server.tick, client)
                    if fixture_error:
                        break
                now = time.time()
                cur = (run / "local-run.log").stat().st_size
                if cur != size: size, grew = cur, now
                if now - start >= a.seconds: status = "timeout"; break
                if now - grew >= a.freeze: status = "frozen"; break
        finally:
            aborted = bool(fixture_error and child.poll() is None)
            fixture.close_child(child)
            log.close()
        if server and not fixture_error:
            fixture_error = fixture.check(server.verify, client)
        if status == "unknown": status = "exited" if child.returncode == 0 else f"failed (exit {child.returncode})"
        if test_javas() and child.poll() is None: raise SystemExit("own test instance did not exit")
    print(f"Status {status}, exit code {child.returncode} after {time.time() - start:.0f} s; no test instance left running")
    text = (run / "local-run.log").read_text(encoding="utf-8", errors="replace")
    for line in text.splitlines():
        low = line.lower()
        if "vesper" in low or ("mixin" in low and ("error" in low or "fail" in low)) or "exception" in low and "vesper" in low:
            print("  ", line[:300])
    crash = sorted((run / "crash-reports").glob("*.txt")) if (run / "crash-reports").exists() else []
    if crash and crash[-1].stat().st_mtime > start:
        print("CRASH REPORT:", crash[-1]); print(crash[-1].read_text(errors="replace")[:4000])
    if (run / "vesper-render.json").exists():
        print("vesper-render.json:", (run / "vesper-render.json").read_text())
    after = bench.read_text(encoding="utf-8").splitlines() if bench.exists() else []
    rows = [r for r in after[len(before):] if r.strip() and not r.startswith("time,")]  # a fresh file starts with its header
    header = after[0] if after else ""
    invalid = []
    if fixture_error or any(p.startswith("vesper.bench.auto") for p in a.prop):
        reasons = [reason for row in (rows or [""]) for reason in validity(header, row)]
        if fixture_error:
            reasons.append(fixture_error)
        if rows and "gamemode" not in header.split(","):
            reasons.append("missing dry creative confirmation or player died")
        reasons.extend(line.split("Vesper benchmark invalid: ", 1)[1] for line in text.splitlines()
                       if "Vesper benchmark invalid: " in line)
        if reasons:
            invalid = rows; status = "invalid: " + "; ".join(reasons)
            if before: bench.write_text("\n".join(before) + "\n", encoding="utf-8")  # keep bad rows out of reports
            else: bench.unlink(missing_ok=True)  # it did not exist: the next run must write a fresh header
    for row in rows:
        print("benchmark:" if not invalid else "INVALID benchmark:", row)
    print("Status", status)
    made = None
    if a.make_world is not None:
        made = False
        if status == "exited" and (rows or not a.cpu_scene) and (run / "saves" / world / "level.dat").exists():
            tpl = world_template(a)
            stage = tpl.with_name(tpl.name + ".new")
            if stage.exists(): shutil.rmtree(stage)
            shutil.copytree(run / "saves" / world, stage, ignore=shutil.ignore_patterns("session.lock"))
            (stage / ("vesper-normal-world-rd32" if a.cpu_scene else "vesper-normal-world")).write_text(str(a.make_world))
            if tpl.exists(): shutil.rmtree(tpl)
            stage.rename(tpl); made = True
            print("Saved benchmark world template", tpl, f"({sum(f.stat().st_size for f in tpl.rglob('*') if f.is_file()) // 1048576} MB)")
        else:
            print("World template NOT saved (no new level.dat or the run did not exit cleanly).")
    dest = archive(run, a.label, a.setup, start, rows, status)
    if server:
        shutil.copy2(server.log.path, dest / "fixture-console.log")
    print("Saved results to", dest)
    rc = 0 if status == "exited" else (3 if status.startswith("invalid") else 1)
    if made is False: rc = 1
    if rc == 3 and child.returncode and not aborted and (fixture_error or not rows): rc = 1
    findings = crash_doctor(run, start, dest) if fixture_error or rc == 1 or (rc == 3 and not rows) else []
    if not findings and status in ("frozen", "timeout"):
        # A hang has no exception, so CrashDoctor sees nothing: record where the log stopped instead.
        tail = [l for l in (run / "local-run.log").read_text(encoding="utf-8", errors="replace").splitlines() if l.strip()][-12:]
        findings = [{"cause": "FROZEN" if status == "frozen" else "TIMEOUT",
                     "summary": f"The game stopped logging and was closed by the runner ({status}). Last line: {tail[-1][:200] if tail else '-'}",
                     "evidence": tail, "fixes": [{"action": "BISECT", "target": "", "detail": "", "risk": 1}]}]
        (dest / "diagnosis.json").write_text(json.dumps(findings, indent=1), encoding="utf-8")
        print("DIAGNOSIS", findings[0]["cause"] + ":", findings[0]["summary"])
    if findings and rc == 3: rc = 1  # it crashed rather than benchmarked badly
    return rc, findings, run

if __name__ == "__main__":
    sys.exit(main())
