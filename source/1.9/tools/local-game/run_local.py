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
import argparse, hashlib, json, os, shutil, subprocess, sys, time, urllib.request
from pathlib import Path

HERE = Path(__file__).resolve().parent
BASE = HERE.parent.parent                      # source/1.9
CACHE = Path(os.environ.get("VESPER_DEV_CACHE", Path.home() / ".cache" / "vesper-dev"))
HUD_CACHE = CACHE / "hud-1.21.11"              # filled by tools/build-hud.sh
MC, LOADER = "1.21.11", "0.18.4"
SETUPS = {
    "vanilla": {"fabric-api"},
    "sodium": "core",
    "velocity": ["core", "oneclient", "extra-render", "threadtweak", "krypton", "c2me-fabric", "fast-ip-ping",
                 "fadeless", "reload", "optional-performance", "perf-visual", "perf-loading", "perf-dep"],
}

def get(url, dest, digest=None, algo="sha512"):
    dest = Path(dest)
    if dest.exists() and dest.stat().st_size and (digest is None or hashlib.new(algo, dest.read_bytes()).hexdigest() == digest):
        return dest
    dest.parent.mkdir(parents=True, exist_ok=True)
    req = urllib.request.Request(url, headers={"User-Agent": "vesper-dev-local-test"})
    with urllib.request.urlopen(req, timeout=120) as r:
        data = r.read()
    if digest and hashlib.new(algo, data).hexdigest() != digest:
        raise SystemExit(f"checksum mismatch for {url}")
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

def classpath():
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

def mods(setup):
    want = SETUPS[setup]
    rows = [r.split("\t") for r in (BASE / "resources" / "catalog.tsv").read_text(encoding="utf-8").splitlines() if r.strip()]
    byslug = {r[2]: r for r in rows}
    if isinstance(want, set):
        picked = {r[2] for r in rows if r[1] in want}
    else:
        groups = {want} if isinstance(want, str) else set(want)
        picked = {r[2] for r in rows if r[0] in groups}
    todo = list(picked)
    while todo:  # dependencies, as boot.py resolves them
        r = byslug.get(todo.pop())
        for dep in (r[6].split(",") if r and len(r) > 6 and r[6] else []):
            if dep in byslug and dep not in picked:
                picked.add(dep); todo.append(dep)
    return [get(byslug[s][5], CACHE / "mods" / byslug[s][3], byslug[s][4]) for s in sorted(picked)]

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--setup", choices=SETUPS, default="sodium")
    ap.add_argument("--world", help="world folder to copy in (e.g. a profile's saves/New World)")
    ap.add_argument("--hud", default=str(BASE / "build" / "vesper-hud.jar"))
    ap.add_argument("--no-hud", action="store_true")
    ap.add_argument("--prop", action="append", default=[], help="system property key=value (repeatable)")
    ap.add_argument("--label", default="")
    ap.add_argument("--seconds", type=int, default=120, help="hard stop after this many seconds")
    ap.add_argument("--xmx", default="4G")
    a = ap.parse_args()

    run = CACHE / "local-game" / a.setup
    (run / "mods").mkdir(parents=True, exist_ok=True)
    for old in (run / "mods").glob("*.jar"):
        old.unlink()
    for m in mods(a.setup):
        shutil.copy2(m, run / "mods" / m.name)
    if not a.no_hud:
        shutil.copy2(a.hud, run / "mods" / "Vesper-HUD.jar")
    world = None
    if a.world:
        world = "vesper-local-test"
        dest = run / "saves" / world
        if dest.exists():
            shutil.rmtree(dest)
        shutil.copytree(a.world, dest, ignore=shutil.ignore_patterns("session.lock"))
    (run / "assets" / "indexes").mkdir(parents=True, exist_ok=True)
    (run / "assets" / "indexes" / "local.json").write_text('{"objects":{}}')
    opts = run / "options.txt"
    if not opts.exists():  # same window and limits for every run; no first-run screens
        opts.write_text("onboardAccessibility:false\nmaxFps:260\nenableVsync:false\nrenderDistance:12\nsimulationDistance:8\n"
                        "fullscreen:false\noverrideWidth:1600\noverrideHeight:900\nnarrator:0\npauseOnLostFocus:false\n")
    for f in ("vesper-render.json",):
        (run / f).unlink(missing_ok=True)
    cp, main_class = classpath()
    props = [f"-D{p}" for p in a.prop] + ([f"-Dvesper.bench.label={a.label}"] if a.label else [])
    cmd = ["java", f"-Xmx{a.xmx}", "-XX:+UseG1GC", *props, "-cp", os.pathsep.join(str(j) for j in cp), main_class,
           "--username", "VesperLocalTest", "--accessToken", "0", "--version", MC, "--gameDir", ".",
           "--assetsDir", "assets", "--assetIndex", "local", "--width", "1600", "--height", "900"]
    if world:
        cmd += ["--quickPlaySingleplayer", world]
    bench = run / "vesper-benchmarks.csv"
    before = bench.read_text(encoding="utf-8").splitlines() if bench.exists() else []
    print(f"Running {a.setup} ({len(list((run / 'mods').glob('*.jar')))} mods) in {run}", flush=True)
    log = open(run / "local-run.log", "w", encoding="utf-8", errors="replace")
    child = subprocess.Popen(cmd, cwd=run, stdout=log, stderr=subprocess.STDOUT)
    start = time.time()
    try:
        while child.poll() is None and time.time() - start < a.seconds:
            time.sleep(1)
    finally:
        if child.poll() is None:
            child.terminate()
            try: child.wait(20)
            except subprocess.TimeoutExpired: child.kill()
        log.close()
    print(f"Exit code {child.returncode} after {time.time() - start:.0f} s")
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
    for row in after[len(before):]:
        print("benchmark:", row)
    return 0 if child.returncode in (0, None) or not crash else 1

if __name__ == "__main__":
    sys.exit(main())
