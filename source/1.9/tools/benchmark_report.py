#!/usr/bin/env python3
"""Compare Vesper benchmark runs across profiles and presets.

Every run of Right Shift > Benchmark in game adds a line to the profile's
.minecraft/vesper-benchmarks.csv. This script reads those files and prints,
for each profile, preset and Java tuning, the median of your runs so you can
see which setup is actually smoother on your computer.

    python3 benchmark_report.py                 # every Vesper profile on this computer
    python3 benchmark_report.py path/to/profile # one profile (or a .csv file)

Nothing is uploaded and nothing is estimated: the numbers are your own frames.
"""
import csv, os, statistics, sys
from pathlib import Path

def vesper_home():
    candidates = [Path.home() / 'Library/Application Support/Vesper'] if sys.platform == 'darwin' else []
    candidates += [Path.home() / '.vesper-client', Path.home() / '.sonder-client']
    return next((c for c in candidates if c.is_dir()), candidates[0])

def find_files(args):
    if args:
        for a in map(Path, args):
            if a.suffix == '.csv':
                yield a, a.parent.parent.name
            else:
                for f in a.rglob('vesper-benchmarks.csv'):
                    yield f, profile_name(f)
        return
    for f in vesper_home().rglob('vesper-benchmarks.csv'):
        yield f, profile_name(f)

def profile_name(csv_file):
    folder = csv_file.parent.parent
    for props in ('vesper.properties', 'sonder.properties'):
        p = folder / props
        if p.is_file():
            for line in p.read_text(errors='replace').splitlines():
                if line.startswith('name='):
                    return line[5:].encode().decode('unicode_escape')
    return folder.name

def main():
    groups = {}
    for f, profile in find_files(sys.argv[1:]):
        with f.open(newline='') as fh:
            for row in csv.DictReader(fh):
                try:
                    key = (profile, row.get('preset') or 'custom', row.get('tuning') or 'unknown')
                    groups.setdefault(key, []).append(row)
                except (KeyError, ValueError):
                    continue
    if not groups:
        print('No benchmark results yet. In game, press Right Shift > Benchmark and play for 60 seconds.')
        return 1
    print(f"{'Profile':24} {'Preset':30} {'Java':12} {'Runs':>4} {'Avg FPS':>8} {'1% low':>7} {'0.1% low':>9} {'Spread ms':>9}")
    for (profile, preset, tuning), rows in sorted(groups.items()):
        def med(col):
            vals = [float(r[col]) for r in rows if r.get(col) not in (None, '')]
            return f'{statistics.median(vals):.0f}' if vals else '-'
        spread = [float(r['frame_time_spread_ms']) for r in rows if r.get('frame_time_spread_ms')]
        print(f"{profile[:24]:24} {preset.replace('-', ' ')[:30]:30} {tuning[:12]:12} {len(rows):>4} "
              f"{med('average_fps'):>8} {med('low_1_percent'):>7} {med('low_0_1_percent'):>9} "
              f"{(f'{statistics.median(spread):.1f}' if spread else '-'):>9}")
    print('\nMedians of your runs. Run each setup at least 3 times in the same place for a fair comparison.')
    return 0

if __name__ == '__main__':
    sys.exit(main())
