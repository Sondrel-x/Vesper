"""Feather wing drafts with strictly structured feathers: each flight feather is a 3-column strip
(separator, highlight, body) running from its root to a rounded tip; coverts are staggered
scale rows. Hand-picked roots and tips set the silhouette."""
from canvas import Canvas

W, H = 30, 32


def edge_y(x):
    # Leading edge: shoulder at (0,13), wrist peak at (13,1), wingtip shoulder at (29,15).
    pts = [(0, 14), (2, 10), (4, 7), (6, 4.6), (8, 2.8), (10, 1.4), (12, 1), (14, 1.4), (17, 3), (20, 5), (23, 7.4), (26, 10.4), (29, 14)]
    for (x0, y0), (x1, y1) in zip(pts, pts[1:]):
        if x0 <= x <= x1:
            return round(y0 + (y1 - y0) * (x - x0) / (x1 - x0))
    return 13


def strip(c, rx, ry, tx, ty, shades):
    """One flight feather. shades: (sep, highlight, body, tip_body)."""
    sep, hl, body, tipc = shades
    for y in range(ry, ty + 1):
        t = (y - ry) / max(1, ty - ry)
        x = round(rx + (tx - rx) * t)
        last = y == ty
        near = ty - y < 4
        if not last:
            c.set(x, y, sep)
        c.set(x + 1, y, (tipc if near else (hl if t < .35 else body)) if not last else tipc)
        c.set(x + 2, y, tipc if near else body)
        if last:
            c.set(x + 2, y, '.') if False else None


def scales(c, row_off, shift, glyph):
    """Staggered rows of 3x3 scales following the leading edge."""
    for x in range(W):
        top = edge_y(x) + row_off
        gx = (x + shift) % 3
        for d, line in enumerate(glyph):
            y = top + d
            if 0 <= y < H and c.get(x, y) != '.':
                c.set(x, y, line[gx])


def close_gaps(c, fill):
    for y in range(H):
        xs = [x for x in range(W) if c.get(x, y) != '.']
        if xs:
            for x in range(xs[0], xs[-1] + 1):
                if c.get(x, y) == '.':
                    c.set(x, y, fill)


def wing(name, header, primaries, secondaries, shades=('2', '5', '4', '3'), cov=(('555', '544', '244'), ('544', '444', '233'), ('444', '343', '232')),
         edge=('c', 'd'), glow=None, holes=()):
    c = Canvas(W, H)
    # Flight feathers, inner to outer so each strip's separator overlaps its left neighbour.
    for rx, tx, ty in secondaries + primaries:
        ry = edge_y(rx + 1) + 5
        strip(c, rx, ry, tx, ty, shades)
    # Fill the covert region above the roots before laying scale rows.
    for x in range(W):
        for y in range(edge_y(x), edge_y(x) + 8):
            if y < H and (c.get(x, y) != '.' or any(c.get(x, yy) != '.' for yy in range(y, y + 6))):
                c.set(x, y, cov[1][1])
    close_gaps(c, shades[3])
    scales(c, 7, 1, cov[2])
    scales(c, 4, 0, cov[1])
    scales(c, 1, 2, cov[0])
    for rx, tx, ty in secondaries + primaries:
        c.set(tx, ty, '.'); c.set(tx, ty - 1, shades[0])
    for x, y in holes:
        c.set(x, y, '.')
    c.outline(set('2345'), '1')
    # Rounded feather tips: clear the outline pixel at each separator's end.
    if glow:
        for x in range(W):
            ys = [y for y in range(H) if c.get(x, y) != '.']
            if ys and ys[-1] > 15 and c.get(x, ys[-1] - 1) in '345':
                c.set(x, ys[-1] - 1, glow)
    for x in range(W):
        y = edge_y(x)
        c.set(x, y, edge[1] if x % 4 == 1 else edge[0])
        if c.get(x, y - 1) == '1':
            c.set(x, y - 1, '.')
    c.save(name, header)
    return c


# (root x, tip x, tip y) for each flight feather; roots step 2 columns.
SECONDARIES = [(0, 0, 24), (3, 3, 26), (6, 7, 27), (9, 10, 28)]
PRIMARIES = [(12, 13, 29), (15, 17, 30), (18, 21, 31), (21, 24, 30), (24, 26, 28), (26, 27, 25)]

if __name__ == '__main__':
    wing('seraph', '# Seraph wing (left wing, seen from behind). primary: plumage, secondary: gilt edge, glow: tips\n',
         PRIMARIES, SECONDARIES, glow='x')
    wing('fallen', '# Fallen wing (left). Moulted, uneven primaries.\n',
         [(12, 14, 27), (15, 18, 30), (18, 21, 26), (21, 24, 29), (24, 26, 24), (26, 27, 22)],
         [(0, 0, 22), (3, 3, 26), (6, 7, 24), (9, 10, 28)], edge=('a', 'b'))
