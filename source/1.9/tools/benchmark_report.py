#!/usr/bin/env python3
"""Report median Vesper benchmark results by label or profile/preset/tuning."""
import argparse, csv, statistics, sys
from decimal import Decimal, InvalidOperation
from pathlib import Path

def vesper_home():
    candidates = [Path.home() / 'Library/Application Support/Vesper'] if sys.platform == 'darwin' else []
    candidates += [Path.home() / '.vesper-client', Path.home() / '.sonder-client']
    return next((c for c in candidates if c.is_dir()), candidates[0])

def find_files(args):
    if args:
        for a in map(Path, args):
            if a.suffix == '.csv':
                yield a, profile_name(a)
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

METRICS = ('Avg FPS', 'Median FPS', '1% low', '0.1% low', 'Spread ms')

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--compare', nargs=2, metavar=('A', 'B'), help='percent change from A to B')
    parser.add_argument('paths', nargs='*', help='CSV files or profile folders (default all profiles)')
    args = parser.parse_args()
    groups = {}
    for f, profile in find_files(args.paths):
        with f.open(newline='', encoding='utf-8-sig') as fh:
            rows = csv.reader(fh)
            next(rows, None)  # An old header can precede both old and extended rows.
            for row in rows:
                if len(row) < 6:
                    continue
                row += [''] * max(0, 16 - len(row))
                key = (row[15],) if row[15] else (profile, row[6] or 'custom', row[5] or 'unknown')
                try:
                    values = (Decimal(row[1]), Decimal(row[8]) if row[8] else None,
                              Decimal(row[2]), Decimal(row[3]), Decimal(row[7]) if row[7] else None)
                    if any(v is not None and not v.is_finite() for v in values):
                        continue
                except InvalidOperation:
                    continue
                groups.setdefault(key, []).append(values)
    if not groups:
        print('No benchmark results yet. In game, press Right Shift > Benchmark.')
        return 1
    summary = {}
    print(f"{'Label or profile/preset/tuning':32} Runs", *(f'{m:>10}' for m in METRICS))
    for key, runs in sorted(groups.items()):
        medians = []
        for column in zip(*runs):
            samples = [v for v in column if v is not None]
            medians.append(statistics.median(samples) if samples else None)
        summary[key] = medians
        print(f"{'/'.join(key):32} {len(runs):4}", *(f'{v:10.2f}' if v is not None else '         -' for v in medians))
    if args.compare:
        a, b = args.compare
        for label in args.compare:
            if (label,) not in groups:
                parser.error(f'unknown label {label!r}')
            if len(groups[label,]) < 3:
                print(f'Warning: {label} has fewer than 3 runs.')
        print(f'Change from {a} to {b} (lower spread is better)')
        for name, old, new in zip(METRICS, summary[a,], summary[b,]):
            if not old or new is None:
                print(f'{name:10} n/a')
                continue
            change = 100 * (new - old) / old
            noise = ' within noise' if abs(change) < 3 else ''
            print(f'{name:10} {change:+.2f}%{noise}')
    return 0

if __name__ == '__main__':
    sys.exit(main())
