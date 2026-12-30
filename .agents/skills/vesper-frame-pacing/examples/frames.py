#!/usr/bin/env python3
"""Frame-time numbers the way Vesper's BenchStats.java counts them. Standard library only.

  python3 frames.py times.txt          one frame time in ms per line
  python3 frames.py selftest
For comparing two builds use Vesper's own source/1.9/tools/benchmark_report.py --compare A B.
"""
import math, sys


def stats(ms):
    s = sorted(ms)
    n = len(s)
    if not n:
        raise ValueError('no frames')

    def low(share):  # average FPS of the slowest share of frames, not the percentile frame
        k = max(1, math.floor(n * share + .5))
        return k * 1000 / sum(s[-k:])
    mean = sum(s) / n
    return {'average_fps': 1000 / mean, 'low_1': low(.01), 'low_01': low(.001),
            'spread_ms': math.sqrt(sum((t - mean) ** 2 for t in s) / n), 'p99_ms': s[n - 1 - n // 100], 'p999_ms': s[n - 1 - n // 1000]}


def selftest():
    # 990 smooth frames and 10 slow ones: the average hardly moves, the 1% low falls to 20 FPS.
    r = stats([5] * 990 + [50] * 10)
    assert round(r['average_fps'], 1) == 183.5 and round(r['low_1'], 6) == 20 and r['p99_ms'] == 5 and r['p999_ms'] == 50
    # Same average, uneven pacing: only the spread shows it.
    even, uneven = stats([10] * 1000), stats([5, 15] * 500)
    assert even['average_fps'] == uneven['average_fps'] and even['spread_ms'] == 0 and uneven['spread_ms'] == 5
    print('frames.py verified.')


if __name__ == '__main__':
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    if sys.argv[1] == 'selftest':
        selftest()
    else:
        for k, v in stats([float(x) for x in open(sys.argv[1]).read().split()]).items():
            print(f'{k:12} {v:9.2f}')
