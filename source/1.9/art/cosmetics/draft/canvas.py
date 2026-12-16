"""A small pixel canvas for drafting palette-letter textures. Drafts are written to textures/*.txt,
which are the source of truth and can be touched up by hand afterwards."""
import math
from pathlib import Path

OUT = Path(__file__).resolve().parents[1] / 'textures'


class Canvas:
    def __init__(self, w, h):
        self.w, self.h = w, h
        self.px = [['.'] * w for _ in range(h)]

    def get(self, x, y):
        return self.px[y][x] if 0 <= x < self.w and 0 <= y < self.h else '.'

    def set(self, x, y, c):
        x, y = int(round(x)), int(round(y))
        if 0 <= x < self.w and 0 <= y < self.h:
            self.px[y][x] = c

    def rect(self, x0, y0, x1, y1, c):
        for y in range(y0, y1 + 1):
            for x in range(x0, x1 + 1):
                self.set(x, y, c)

    def line(self, x0, y0, x1, y1, c):
        n = int(max(abs(x1 - x0), abs(y1 - y0))) + 1
        for i in range(n + 1):
            t = i / max(1, n)
            self.set(x0 + (x1 - x0) * t, y0 + (y1 - y0) * t, c)

    def poly(self, pts, c):
        ys = [p[1] for p in pts]
        for y in range(max(0, int(min(ys))), min(self.h, int(max(ys)) + 1)):
            cy = y + .5
            xs = []
            for (x0, y0), (x1, y1) in zip(pts, pts[1:] + pts[:1]):
                if (y0 <= cy < y1) or (y1 <= cy < y0):
                    xs.append(x0 + (cy - y0) * (x1 - x0) / (y1 - y0))
            xs.sort()
            for a, b in zip(xs[::2], xs[1::2]):
                for x in range(int(math.floor(a + .5)), int(math.floor(b + .5))):
                    self.set(x, y, c)

    def outline(self, fill_letters, edge, only_empty_neighbors=True):
        """Replace boundary pixels of the given letters with 'edge'."""
        marks = []
        for y in range(self.h):
            for x in range(self.w):
                if self.px[y][x] in fill_letters:
                    for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                        if self.get(x + dx, y + dy) == '.':
                            marks.append((x, y)); break
        for x, y in marks:
            self.px[y][x] = edge

    def mirror_h(self):
        self.px = [list(reversed(r)) for r in self.px]

    def paste(self, other, ox, oy):
        for y in range(other.h):
            for x in range(other.w):
                if other.px[y][x] != '.':
                    self.set(ox + x, oy + y, other.px[y][x])

    def text(self):
        return '\n'.join(''.join(r) for r in self.px) + '\n'

    def save(self, name, header=''):
        (OUT / f'{name}.txt').write_text(header + self.text())
