"""Drafts for the wing textures. Each texture is one wing (the left one); the model mirrors it.

Panels: columns 0-9 are the inner arm, 10-20 the forearm, 21-31 the hand. The model hinges at
those column boundaries, so silhouettes are painted as one continuous open wing.
"""
import math
from canvas import Canvas

W, H = 30, 32


def feather(c, x, y, angle, length, width, shade=None, shaft=False, sep='2'):
    """A tapered, round-tipped feather from root (x, y) at 'angle' degrees (0 = +x, 90 = down).
    Body shading runs from light at the root to darker at the tip; one trailing-edge line
    separates it from the feather it overlaps."""
    a = math.radians(angle)
    dx, dy = math.cos(a), math.sin(a)
    nx, ny = -dy, dx
    shade = shade or ['4', '4', '3', '3', '3', '2']
    steps = max(4, int(length * 2))
    for i in range(steps + 1):
        t = i / steps
        wt = width * (0.8 + 0.2 * math.sin(min(1, t * 2) * math.pi / 2))
        if t > .72:
            wt *= max(0.0, 1 - ((t - .72) / .28) ** 2) ** .5
        cx, cy = x + dx * length * t, y + dy * length * t
        body = shade[min(len(shade) - 1, int(t * len(shade)))]
        k = -wt / 2
        while k <= wt / 2:
            edge = k < -wt / 2 + .9
            c.set(cx + nx * k, cy + ny * k, sep if edge and sep else body)
            k += .35
    if shaft:
        c.line(x + dx * 2, y + dy * 2, x + dx * length * .75, y + dy * length * .75, '4')


def toward(c, x, y, tx, ty, width, **kw):
    feather(c, x, y, math.degrees(math.atan2(ty - y, tx - x)), math.hypot(tx - x, ty - y), width, **kw)


def feathered(name, glow_tips=False, ragged=0, edge='c', header='', covert_rows=2, body=None):
    c = Canvas(W, H)
    body = body or ['5', '4', '4', '4', '3', '3']
    def edge_y(x):
        return 13 - x * 12 / 12 if x <= 12 else 1 + (x - 12) * 6 / 17
    # Primaries: tips sweep out to a point at the lower outer corner.
    for i in range(6, -1, -1):
        rx = 13 + i * 2.6
        tx = 15 + i * 2.2
        ty = 31 - (i - 3) ** 2 * .35 - (ragged if ragged and i % 2 else 0)
        toward(c, rx, edge_y(rx) + .5, tx, ty, 4.4, shaft=True, shade=body)
    # Secondaries: a continuous trailing edge from the body to the wrist.
    for i in range(5, -1, -1):
        rx = 1 + i * 2.3
        tx = rx + 1.2
        ty = 28.5 + i * .35 - (ragged if ragged and i % 3 == 1 else 0)
        toward(c, rx, edge_y(rx) + .5, tx, ty, 4.4, shade=body)
    # Coverts: short, rounded, lighter rows over the roots.
    for row in range(covert_rows):
        for i in range(12, -1, -1):
            rx = .5 + i * 2.4
            if rx > 28:
                continue
            feather(c, rx, edge_y(rx) + .6 + row * 3.4, 98 - rx * 1.2, 6 - row * .6, 3.8,
                    shade=['5', '5', '4', '4'] if row == 0 else ['5', '4', '4', '3'])
    if glow_tips:
        marks = [(x, y) for y in range(14, H) for x in range(W) if c.get(x, y) != '.' and c.get(x, y + 1) == '.']
        for x, y in marks:
            c.set(x, y, 'x')
    c.outline(set('2345'), '1')
    for x in range(0, 30):
        y = edge_y(x)
        c.set(x, y, edge)
        if c.get(x, int(round(y)) + 1) not in '.':
            c.set(x, y + 1, 'b')
        if x % 5 == 2:
            c.set(x, y, 'd')
    c.save(name, header)
    return c


def membrane(name, fingers=4, scallop=3, spikes=False, tatter=0, header=''):
    """Bat or dragon wing: bone 'fingers' in the secondary channel, membrane in primary."""
    c = Canvas(W, H)
    wrist = (12, 1)
    tips = [(29, 9), (29, 21), (23, 29), (14, 30), (6, 26)][:fingers + 1]
    # Membrane between consecutive fingers with an inward-curving scalloped trailing edge.
    root = (0, 14)
    pts = [root, (3, 8), wrist]
    for i, (tx, ty) in enumerate(tips):
        pts.append((tx, ty))
        if i + 1 < len(tips):
            nx, ny = tips[i + 1]
            mx, my = (tx + nx) / 2, (ty + ny) / 2
            # Pull the midpoint toward the wrist for the scallop.
            pts.append((mx + (wrist[0] - mx) * .22 * scallop / 3, my + (wrist[1] - my) * .22 * scallop / 3))
    pts.append((0, 22))
    c.poly(pts, '3')
    # Soft shading: membrane is lighter near the bones.
    for y in range(H):
        for x in range(W):
            if c.get(x, y) == '3':
                d = min(dist_seg(x, y, wrist, t) for t in tips)
                c.set(x, y, '4' if d < 1.6 else ('3' if d < 3.6 else '2'))
    if tatter:
        for i, (tx, ty) in enumerate(tips[1:], 1):
            px, py = tips[i - 1]
            for k in range(tatter):
                t = (k + 1) / (tatter + 1)
                hx, hy = px + (tx - px) * t, py + (ty - py) * t
                hx += (wrist[0] - hx) * .2; hy += (wrist[1] - hy) * .2
                for r in range(3):
                    c.set(hx + r * .3, hy - r, '.')
    c.outline(set('234'), '1')
    # Fingers and the arm bone.
    c.line(root[0], root[1] - 1, wrist[0], wrist[1], 'c')
    c.line(root[0], root[1], wrist[0], wrist[1] + 1, 'b')
    for tx, ty in tips:
        c.line(wrist[0], wrist[1], tx, ty, 'b')
        c.line(wrist[0], wrist[1] - 1, tx - .5, ty - 1, 'c')
    c.set(wrist[0], wrist[1], 'd'); c.set(wrist[0], wrist[1] - 1, 'e')
    if spikes:
        # Claw at the wrist and spines along the leading edge.
        c.line(wrist[0], wrist[1], wrist[0] - 1, wrist[1] - 2, 'A')
        c.set(wrist[0] - 1, wrist[1] - 2, 'C')
        for x in range(15, 28, 4):
            y = 1 + (x - 12) * 8 / 17
            c.set(x, y - 1, 'B'); c.set(x + 1, y - 1, 'C'); c.set(x + 1, y - 2, 'D')
    c.save(name, header)
    return c


def dist_seg(x, y, a, b):
    ax, ay = a; bx, by = b
    vx, vy = bx - ax, by - ay
    t = max(0, min(1, ((x - ax) * vx + (y - ay) * vy) / (vx * vx + vy * vy)))
    return math.hypot(x - ax - vx * t, y - ay - vy * t)


if __name__ == '__main__':
    membrane('demon', fingers=4, header='# Demon wing (left). primary: membrane, secondary: bone.\n')
    membrane('drake', fingers=4, spikes=True, header='# Drake wing (left). accent: claws and spines.\n')
    membrane('nightfall', fingers=4, tatter=2, header='# Nightfall wing (left). Torn membrane.\n')
