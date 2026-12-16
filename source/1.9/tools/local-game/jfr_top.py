#!/usr/bin/env python3
"""Summarise a JFR recording: hottest methods (top frame and inclusive, render thread or all threads)
and top allocation sites. Needs the JDK's `jfr` tool. usage: py jfr_top.py profile.jfr [--thread "Render thread"] [-n 30]"""
import argparse, collections, json, subprocess, sys

def events(path, name):
    out = subprocess.run(["jfr", "print", "--json", "--events", name, path], capture_output=True, text=True, encoding="utf-8", errors="replace")
    if out.returncode:
        sys.exit(out.stderr)
    return json.loads(out.stdout)["recording"]["events"]

def frames(e):
    st = e["values"].get("stackTrace") or {}
    return [f["method"]["type"]["name"] + "." + f["method"]["name"] for f in st.get("frames", [])]

def main():
    ap = argparse.ArgumentParser(); ap.add_argument("jfr"); ap.add_argument("--thread", default="Render thread"); ap.add_argument("-n", type=int, default=25)
    a = ap.parse_args()
    samples = [e for e in events(a.jfr, "jdk.ExecutionSample")
               if not a.thread or (e["values"].get("sampledThread") or {}).get("javaName") == a.thread]
    top, incl = collections.Counter(), collections.Counter()
    for e in samples:
        fr = frames(e)
        if fr:
            top[fr[0]] += 1
            for m in set(fr): incl[m] += 1
    n = max(1, len(samples))
    print(f"{len(samples)} CPU samples on '{a.thread or 'all threads'}'")
    print("\nTop frames (self time):")
    for m, c in top.most_common(a.n): print(f"  {100*c/n:5.1f}%  {m}")
    print("\nInclusive (method on stack):")
    for m, c in incl.most_common(a.n): print(f"  {100*c/n:5.1f}%  {m}")
    alloc = collections.Counter()
    for e in events(a.jfr, "jdk.ObjectAllocationSample"):
        fr = frames(e)
        if fr: alloc[(e["values"]["objectClass"]["name"], fr[0])] += e["values"].get("weight", 0)
    total = sum(alloc.values()) or 1
    print(f"\nAllocation (sampled weight, {total/1048576:.0f} MB total):")
    for (cls, m), w in alloc.most_common(a.n): print(f"  {100*w/total:5.1f}%  {cls:40s} at {m}")
    gcs = events(a.jfr, "jdk.GarbageCollection")
    def secs(v):
        s = str(v or "PT0S")
        if s.startswith("PT"): s = s[2:]
        total, num = 0.0, ""
        for ch in s:
            if ch.isdigit() or ch == ".": num += ch
            else:
                total += float(num or 0) * {"H": 3600, "M": 60, "S": 1}.get(ch, 0); num = ""
        return total
    pauses = sorted((secs(g["values"].get("longestPause")) * 1000 for g in gcs), reverse=True)
    print(f"\nGC: {len(gcs)} collections, longest pauses (ms): {', '.join(f'{x:.1f}' for x in pauses[:8])}")

if __name__ == "__main__":
    main()
