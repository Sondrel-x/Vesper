"""Draft the voxel accessories (halos, headwear, face, ears, tails, back pieces, scarf, wrist).

Each piece is authored here as bones of box cubes (vanilla box UV). The script packs the UVs, paints a
palette-letter texture with per-face bevels and pattern hooks, and writes models/<name>.json and
textures/<name>.txt. Those outputs are the source of truth for bake.py and can be touched up by hand.

Run: python3 art/cosmetics/draft/pieces.py
"""
import json
import math
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent
sys.path.insert(0, str(ROOT))
from vcm import cube_quads, RAMPS  # noqa: E402

LETTERS = {c: RAMPS[c] for c in RAMPS}
SHORT = {'p': 'primary', 's': 'secondary', 'a': 'accent', 'g': 'glow'}


def L(ch, shade):
    """Palette letter for channel shorthand p/s/a/g at shade 0..4 (3 is the chosen colour)."""
    if ch in ('k', 'K', 'W', '.'):
        return ch
    return LETTERS[SHORT[ch]][max(0, min(4, shade))]


class Piece:
    def __init__(self, name, attach, render='cutout'):
        self.name, self.attach, self.render = name, attach, render
        self.bones = []
        self.cubes = []          # (bone_name, cube dict, painter)
        self.mirror = []
        self.detail = []
        self.alpha = {}

    def bone(self, name, pivot, parent=None, rot=None, detail=False):
        b = {'name': name, 'pivot': list(pivot)}
        if parent:
            b['parent'] = parent
        if rot:
            b['rot'] = list(rot)
        self.bones.append(b)
        if detail:
            self.detail.append(name)
        return name

    def cube(self, bone, frm, size, ch='p', paint=None, inflate=0, hide=None):
        c = {'from': [round(v, 3) for v in frm], 'size': list(size)}
        if inflate:
            c['inflate'] = inflate
        if hide:
            c['hide'] = hide
        self.cubes.append((bone, c, paint or flat(ch)))

    # ------------------------------------------------------------ output
    def build(self):
        rects = []
        for i, (_, c, _) in enumerate(self.cubes):
            w, h, d = c['size']
            rects.append((i, 2 * d + 2 * w, d + h))
        tw, th, place = pack(rects)
        tex = [['.'] * tw for _ in range(th)]
        for (bone, c, paint), (i, _, _) in zip(self.cubes, rects):
            c['uv'] = list(place[i])
            for quad in cube_quads(c, tw, th):
                fill_face(tex, quad, c, paint, tw, th)
        model = {'attach': self.attach, 'size': [tw, th]}
        if self.render != 'cutout':
            model['render'] = self.render
        bones = []
        for b in self.bones:
            b = dict(b)
            cubes = [c for bn, c, _ in self.cubes if bn == b['name']]
            if cubes:
                b['cubes'] = cubes
            bones.append(b)
        model['bones'] = bones
        if self.mirror:
            model['mirror'] = self.mirror
        if self.detail:
            model['detail'] = self.detail
        (ROOT / 'models' / f'{self.name}.json').write_text(json.dumps(model, indent=1))
        head = [f'# {self.name}: drafted by draft/pieces.py (voxel accessory, box UV).']
        head += [f'#alpha {k} {v}' for k, v in self.alpha.items()]
        (ROOT / 'textures' / f'{self.name}.txt').write_text('\n'.join(head + [''.join(r) for r in tex]) + '\n')
        from vcm import Model
        return len(Model(self.name).quads())


def pack(rects):
    """Shelf-pack (index, w, h) rectangles into the smallest power-of-two texture that fits."""
    order = sorted(rects, key=lambda r: (-r[2], -r[1]))
    for tw in (16, 32, 64, 128, 256):
        x = y = shelf = 0
        place = {}
        ok = True
        for i, w, h in order:
            if w > tw:
                ok = False
                break
            if x + w > tw:
                y += shelf
                x = shelf = 0
            place[i] = (x, y)
            x += w
            shelf = max(shelf, h)
        th = y + shelf
        if ok and th <= tw:
            th2 = 16
            while th2 < th:
                th2 *= 2
            return tw, th2, place
    raise ValueError('pieces too large to pack')


def fill_face(tex, quad, cube, paint, tw, th):
    pts = [q[0] for q in quad]
    uvs = [(q[1][0] * tw, q[1][1] * th) for q in quad]
    us = [u for u, _ in uvs]
    vs = [v for _, v in uvs]
    u0, u1, v0, v1 = round(min(us)), round(max(us)), round(min(vs)), round(max(vs))
    # Affine map uv -> xyz from three corners (faces are axis-aligned rectangles).
    (a, ua), (b, ub), (c, uc) = (pts[0], uvs[0]), (pts[1], uvs[1]), (pts[3], uvs[3])
    du1 = (ub[0] - ua[0], ub[1] - ua[1])
    du2 = (uc[0] - ua[0], uc[1] - ua[1])
    det = du1[0] * du2[1] - du1[1] * du2[0]
    x0, y0, z0 = cube['from']
    w, h, d = cube['size']
    centre = (x0 + w / 2, y0 + h / 2, z0 + d / 2)
    fc = [sum(p[i] for p in pts) / 4 for i in range(3)]
    off = [fc[i] - centre[i] for i in range(3)]
    ext = (w / 2, h / 2, d / 2)
    axis = max(range(3), key=lambda i: abs(off[i]) / max(ext[i], 1e-6))
    face = {0: ('right' if off[0] < 0 else 'left'), 1: ('top' if off[1] < 0 else 'bottom'),
            2: ('front' if off[2] < 0 else 'back')}[axis]
    fw, fh = u1 - u0, v1 - v0
    for v in range(v0, v1):
        for u in range(u0, u1):
            if not (0 <= u < tw and 0 <= v < th):
                continue
            pu, pv = u + .5 - ua[0], v + .5 - ua[1]
            s = (pu * du2[1] - pv * du2[0]) / det if det else 0
            t = (du1[0] * pv - du1[1] * pu) / det if det else 0
            p = [a[i] + s * (b[i] - a[i]) + t * (c[i] - a[i]) for i in range(3)]
            # Position inside the face: row 0 is the face's visual top edge for side faces.
            ctx = Ctx(face, p, u - u0, v - v0, fw, fh, cube)
            tex[v][u] = paint(ctx)


class Ctx:
    def __init__(self, face, p, u, v, fw, fh, cube):
        self.face, self.p, self.u, self.v, self.fw, self.fh, self.cube = face, p, u, v, fw, fh, cube
        x0, y0, z0 = cube['from']
        w, h, d = cube['size']
        # Visual edges: is this texel on the top/bottom rim of a side face, or the outer rim of a cap?
        self.top_rim = face not in ('top', 'bottom') and p[1] - y0 < 1
        self.bottom_rim = face not in ('top', 'bottom') and y0 + h - p[1] < 1
        self.big = min(fw, fh) >= 3


def flat(ch, bevel=True):
    """Chosen colour, a highlight on the top rim of side faces and caps, a shadow on bottom rims and undersides."""
    def paint(c):
        if c.face == 'top':
            return L(ch, 4 if c.big else 3)
        if c.face == 'bottom':
            return L(ch, 2)
        if bevel and c.top_rim and c.cube['size'][1] >= 3:
            return L(ch, 4)
        if bevel and c.bottom_rim and c.cube['size'][1] >= 3:
            return L(ch, 2)
        return L(ch, 3)
    return paint


def two(ch_side, ch_cap):
    side, cap = flat(ch_side), flat(ch_cap)
    return lambda c: cap(c) if c.face in ('top', 'bottom') else side(c)


def ring_cells(r_in, r_out, n, centre=0.0, gap=None):
    """Pixel cells (i, j) on an n x n grid, centred, whose centre lies between the radii."""
    out = []
    for j in range(n):
        for i in range(n):
            x = i - n / 2 + .5 + centre
            y = j - n / 2 + .5 + centre
            r = math.hypot(x, y)
            if r_in <= r < r_out:
                ang = math.degrees(math.atan2(y, x)) % 360
                if gap and gap[0] <= ang < gap[1]:
                    continue
                out.append((i, j))
    return out


def runs(cells, n):
    """Merge cells into horizontal runs per row: (i0, j, length)."""
    s = set(cells)
    out = []
    for j in range(n):
        i = 0
        while i < n:
            if (i, j) in s:
                k = i
                while (k, j) in s:
                    k += 1
                out.append((i, j, k - i))
                i = k
            else:
                i += 1
    return out


# =================================================================== pieces

def celestial_halo():
    p = Piece('celestial_halo', 'head')
    p.bone('halo', (0, -11, 0))
    n = 11
    gold = two('s', 'g')
    for i, j, ln in runs(ring_cells(3.9, 5.3, n), n):
        p.cube('halo', (i - n / 2, -11.5, j - n / 2), (ln, 1, 1), paint=lambda c: L('g', 4) if c.face == 'top' else
               L('s', 2) if c.face == 'bottom' else L('g', 3))
    # Four small gilt studs at the compass points.
    for x, z in ((0, -5), (0, 4), (-5, 0), (4, 0)):
        p.cube('halo', (x - .0 if x else -.5, -12, z if z else -.5), (1, 1, 1), paint=gold, inflate=.15)
    return p


def broken_halo():
    p = Piece('broken_halo', 'head')
    p.bone('halo', (0, -11, 0), rot=(12, 0, -14))
    n = 11
    cracked = {(1, 3), (8, 2), (9, 7), (3, 9), (6, 10)}

    def paint(c):
        i = int(c.p[0] + n / 2)
        j = int(c.p[2] + n / 2)
        if c.face == 'top':
            return L('g', 3) if (i, j) in cracked else L('p', 3)
        if c.face == 'bottom':
            return L('p', 1)
        return L('g', 2) if (i + j) % 4 == 0 else L('p', 2)
    for i, j, ln in runs(ring_cells(3.9, 5.3, n, gap=(20, 78)), n):
        p.cube('halo', (i - n / 2, -11.5, j - n / 2), (ln, 1, 1), paint=paint)
    # A fallen shard that drifts below the break.
    p.bone('shard', (4, -10, 3), parent='halo', rot=(25, 30, 40), detail=True)
    p.cube('shard', (3.5, -10.5, 2.5), (2, 1, 1), paint=paint)
    return p


def eclipse_ring():
    p = Piece('eclipse_ring', 'head')
    p.bone('ring', (0, -4, 5.5))
    n = 15

    def paint(c):
        x, y = c.p[0], c.p[1] + 4
        r = math.hypot(x, y)
        if r > 6.6:
            return L('g', 3 if c.face != 'back' else 4)
        if r < 5.6:
            return L('a', 3)
        return 'K' if c.face in ('back', 'front') else L('p', 2)
    for i, j, ln in runs(ring_cells(5.0, 7.4, n), n):
        inner = abs(j - n / 2 + .5) < 4 and ln <= 3     # stacked side runs: their caps touch
        p.cube('ring', (i - n / 2, j - n / 2 - 4, 5), (ln, 1, 1), paint=paint, hide=['up', 'down'] if inner else None)
    return p


def vesper_crown():
    p = Piece('vesper_crown', 'head')
    p.bone('crown', (0, -8, 0))
    dy = 1.5
    gem_at = {(0, 'front'), (0, 'back')}

    def band(c):
        if c.face == 'top':
            return L('s', 4)
        if c.face == 'bottom':
            return L('s', 1)
        on_center = abs(c.p[0]) < .5 and c.face in ('front', 'back')
        side_gem = abs(c.p[2]) < .5 and c.face in ('left', 'right')
        if (on_center or side_gem) and c.p[1] > -9.5 + dy:
            return L('g', 4) if c.p[1] < -8.9 + dy else L('g', 2)
        if c.top_rim:
            return L('s', 4)
        if c.bottom_rim:
            return L('s', 2)
        return L('s', 3)
    del gem_at
    p.cube('crown', (-4.5, -10 + dy, -4.5), (9, 2, 1), paint=band)
    p.cube('crown', (-4.5, -10 + dy, 3.5), (9, 2, 1), paint=band)
    p.cube('crown', (-4.5, -10 + dy, -3.5), (1, 2, 7), paint=band)
    p.cube('crown', (3.5, -10 + dy, -3.5), (1, 2, 7), paint=band)
    gold = flat('s')
    jewel = two('a', 'g')
    # Points: tall at the centres, short at the corners, a gem on each tall point.
    for x, z in ((-.5, -4.5), (-.5, 3.5), (-4.5, -.5), (3.5, -.5)):
        p.cube('crown', (x, -13 + dy, z), (1, 3, 1), paint=gold)
        p.cube('crown', (x, -14 + dy, z), (1, 1, 1), paint=jewel, inflate=.2)
    for x, z in ((-4.5, -4.5), (3.5, -4.5), (-4.5, 3.5), (3.5, 3.5)):
        p.cube('crown', (x, -11.5 + dy, z), (1, 2, 1), paint=gold, inflate=-.05)
    for x, z in ((-2.5, -4.5), (1.5, -4.5), (-2.5, 3.5), (1.5, 3.5)):
        p.cube('crown', (x, -11 + dy, z), (1, 1, 1), paint=gold)
    return p


def demon_horns():
    p = Piece('demon_horns', 'head')

    def horn(c):
        if c.face == 'bottom':
            return L('p', 1)
        if c.face == 'top':
            return L('p', 4)
        ring = math.floor(c.p[1] * 1.0) % 2 == 0
        return L('p', 3 if ring else 2)
    tip = lambda c: L('s', 4) if c.face == 'top' else L('s', 3)
    p.bone('horn_l', (3, -7.5, -1.5), rot=(-12, 0, 48))
    p.cube('horn_l', (2, -10, -2.5), (2, 3, 2), paint=horn, inflate=.35)
    p.bone('horn_l_mid', (3, -10, -1.5), parent='horn_l', rot=(-22, 0, -30))
    p.cube('horn_l_mid', (2, -13, -2.5), (2, 3, 2), paint=horn)
    p.bone('horn_l_tip', (3, -13, -1.5), parent='horn_l_mid', rot=(-30, 0, -26))
    p.cube('horn_l_tip', (2.5, -16, -2), (1, 3, 1), paint=horn, inflate=.1)
    p.cube('horn_l_tip', (2.5, -17, -2), (1, 1, 1), paint=tip, inflate=-.1)
    p.mirror = [['horn_l', 'horn_r']]
    return p


def frost_antlers():
    p = Piece('frost_antlers', 'head')
    shaft = flat('p')
    ice = lambda c: L('g', 4) if c.face == 'top' else L('g', 3)
    p.bone('antler_l', (2.5, -8, 0), rot=(-6, 0, 24))
    p.cube('antler_l', (1.5, -11, -.5), (1, 3, 1), paint=shaft)
    p.bone('antler_l_beam', (2, -11, 0), parent='antler_l', rot=(0, 0, 26))
    p.cube('antler_l_beam', (1.5, -15, -.5), (1, 4, 1), paint=shaft)
    p.cube('antler_l_beam', (1.5, -16, -.5), (1, 1, 1), paint=ice)
    p.bone('antler_l_tine', (2, -13, 0), parent='antler_l_beam', rot=(-30, 0, -45), detail=True)
    p.cube('antler_l_tine', (1.5, -15, -.5), (1, 2, 1), paint=shaft)
    p.cube('antler_l_tine', (1.5, -16, -.5), (1, 1, 1), paint=ice)
    p.bone('antler_l_brow', (2, -10, 0), parent='antler_l', rot=(-65, 0, -20), detail=True)
    p.cube('antler_l_brow', (1.5, -12, -.5), (1, 2, 1), paint=shaft)
    p.mirror = [['antler_l', 'antler_r']]
    return p


def witch_hat():
    p = Piece('witch_hat', 'head')
    p.bone('hat', (0, -8, 0))

    def brim(c):
        if c.face == 'top':
            edge = abs(c.p[0]) > 5 or abs(c.p[2]) > 5
            return L('p', 2 if edge else 3)
        return L('p', 1)

    def cone(c):
        if c.face in ('top', 'bottom'):
            return L('p', 3)
        if c.p[1] > -10.1 and c.cube['size'][0] == 8:
            buckle = abs(c.p[0]) < 1.1 and c.face == 'front'
            return L('g', 4 if buckle else 3) if buckle else L('s', 3)
        return L('p', 3 if c.u % 3 else 2)
    p.cube('hat', (-6, -9, -6), (12, 1, 12), paint=brim)
    p.cube('hat', (-4, -12, -4), (8, 3, 8), paint=cone)
    p.cube('hat', (-3, -15, -3), (6, 3, 6), paint=cone)
    p.bone('hat_tip', (0, -15, 0), parent='hat', rot=(-18, 0, 0))
    p.cube('hat_tip', (-2, -18, -2), (4, 3, 4), paint=cone)
    p.bone('hat_point', (0, -18, 0.5), parent='hat_tip', rot=(-30, 0, 0))
    p.cube('hat_point', (-1, -21, -.5), (2, 3, 2), paint=cone)
    p.cube('hat_point', (-.5, -22, 0), (1, 1, 1), paint=lambda c: L('g', 3))
    return p


def headphones():
    p = Piece('headphones', 'head')
    p.bone('band', (0, -8, 0))
    band = flat('p')

    def cup(c):
        if c.face in ('left', 'right'):
            y, z = c.p[1] + 3, c.p[2]
            r = math.hypot(y, z)
            if 1.0 <= r < 1.9:
                return L('g', 4)
            return L('p', 2) if r >= 1.9 else L('s', 3)
        return L('p', 3)
    p.cube('band', (-4, -9.5, -1), (8, 1, 2), paint=band)
    p.cube('band', (-5, -9, -1), (1, 4, 2), paint=band)
    p.cube('band', (4, -9, -1), (1, 4, 2), paint=band)
    p.cube('band', (-6, -5, -2), (2, 4, 4), paint=cup)
    p.cube('band', (4, -5, -2), (2, 4, 4), paint=cup)
    return p


def visor():
    p = Piece('visor', 'head')
    p.bone('visor', (0, -4, 0))

    def glass(c):
        if c.face == 'front':
            if c.v == 0 or c.v == c.fh - 1:
                return L('p', 2)
            return L('g', 4) if (c.u + c.v) % 5 == 0 else L('g', 3)
        return L('p', 2)
    p.cube('visor', (-4.5, -6, -5), (9, 3, 1), paint=glass)
    p.cube('visor', (-5, -5.5, -4.5), (1, 2, 6), paint=flat('p'))
    p.cube('visor', (4, -5.5, -4.5), (1, 2, 6), paint=flat('p'))
    return p


def round_glasses():
    p = Piece('round_glasses', 'head', render='translucent')
    p.alpha = {'C': 0.5}
    p.bone('glasses', (0, -4, -4))
    rim = flat('s', bevel=False)
    for cx in (-2.5, 1.5):
        x = cx - .5
        p.cube('glasses', (x + .5, -6, -4.6), (2, 1, 1), paint=rim, inflate=-.18)
        p.cube('glasses', (x + .5, -3, -4.6), (2, 1, 1), paint=rim, inflate=-.18)
        p.cube('glasses', (x - .5, -5, -4.6), (1, 2, 1), paint=rim, inflate=-.18)
        p.cube('glasses', (x + 2.5, -5, -4.6), (1, 2, 1), paint=rim, inflate=-.18)
        p.cube('glasses', (x + .5, -5, -4.4), (2, 2, 1), paint=lambda c: 'C' if c.face in ('front', 'back') else '.',
               inflate=-.45, hide=['west', 'east', 'up', 'down'])
    p.cube('glasses', (-1, -5.5, -4.6), (2, 1, 1), paint=rim, inflate=-.35)
    p.cube('glasses', (-4.6, -5.3, -4.4), (1, 1, 5), paint=rim, inflate=-.35)
    p.cube('glasses', (3.6, -5.3, -4.4), (1, 1, 5), paint=rim, inflate=-.35)
    return p


def phantom_mask():
    p = Piece('phantom_mask', 'head', render='translucent')
    p.alpha = {'4': 0.82, '3': 0.82, '5': 0.82, '2': 0.82}
    p.bone('mask', (0, -4, -4))
    eyes = {(-2, -4), (-3, -4), (1, -4), (2, -4)}

    def face(c):
        cell = (math.floor(c.p[0]), math.floor(c.p[1]))
        if c.face in ('front', 'back'):
            if cell in eyes:
                return '.'
            if (cell[0], cell[1] + 1) in eyes or (cell[0], cell[1] - 1) in eyes:
                return L('g', 4)
            if c.p[1] > -1.5 and (cell[0] % 2 == 0):
                return L('p', 2)
            return L('p', 4) if c.p[1] < -6 else L('p', 3)
        return L('p', 2)
    p.cube('mask', (-4, -8, -5), (8, 7, 1), paint=face, inflate=.1)
    p.cube('mask', (-3, -1, -5), (6, 1, 1), paint=face, inflate=.1)
    return p


def ears(name, rows, tilt):
    p = Piece(name, 'head')

    def ear(c):
        if c.face == 'front' and c.cube['size'][0] > 1 and 0 < c.u < c.fw - 1:
            return L('s', 3)
        if c.face == 'top':
            return L('p', 4)
        return L('p', 3)
    p.bone('ear_l', (3, -8, -1), rot=(-6, 0, tilt))
    y = -8
    for k, w in enumerate(rows):
        x = 3 - w / 2
        p.cube('ear_l', (x, y - 1, -1.5), (w, 1, 1), paint=ear)
        y -= 1
    p.mirror = [['ear_l', 'ear_r']]
    return p


def fox_tail():
    p = Piece('fox_tail', 'body')
    fur = flat('p')

    def tip(c):
        return L('s', 4) if c.face == 'top' else L('s', 3)
    p.bone('tail0', (0, 10.5, 2), rot=(-55, 0, 0))
    p.cube('tail0', (-1, 9.5, 2), (2, 2, 3), paint=fur)
    p.bone('tail1', (0, 10.5, 5), parent='tail0', rot=(18, 0, 0))
    p.cube('tail1', (-1.5, 9, 4.5), (3, 3, 4), paint=fur, inflate=.2)
    p.bone('tail2', (0, 10.5, 8.5), parent='tail1', rot=(24, 0, 0))
    p.cube('tail2', (-2, 8.5, 8), (4, 4, 4), paint=fur, inflate=.3)
    p.bone('tail3', (0, 10.5, 12), parent='tail2', rot=(26, 0, 0), detail=True)
    p.cube('tail3', (-1.5, 9, 11.5), (3, 3, 3), paint=tip)
    p.cube('tail3', (-.5, 10, 14.5), (1, 1, 1), paint=tip)
    return p


def demon_tail():
    p = Piece('demon_tail', 'body')
    whip = flat('p', bevel=False)
    p.bone('dtail0', (0, 10.5, 2), rot=(-40, 0, 0))
    p.cube('dtail0', (-.5, 10, 2), (1, 1, 4), paint=whip)
    prev = 'dtail0'
    z = 6
    for k, r in enumerate((14, 18, 22)):
        name = f'dtail{k + 1}'
        p.bone(name, (0, 10.5, z), parent=prev, rot=(r, 0, 0), detail=k == 2)
        p.cube(name, (-.5, 10, z), (1, 1, 3), paint=whip)
        prev, z = name, z + 3
    p.bone('spade', (0, 10.5, z), parent=prev, rot=(0, 0, 45))
    p.cube('spade', (-1.5, 9, z), (3, 3, 1), paint=lambda c: L('s', 4) if c.face == 'top' else
           L('g', 3) if c.face in ('left', 'right') else L('s', 3))
    return p


def floating_crystal():
    p = Piece('floating_crystal', 'body')
    p.bone('crystal', (-7, -2, 4), rot=(0, 45, 0))

    def gem(c):
        if c.cube['size'][0] == 3:
            if c.face == 'top' or (c.u == 1 and c.v == 1):
                return L('g', 4)
            return L('a', 4) if c.u == 0 else L('a', 2) if c.u == 2 else L('a', 3)
        return L('a', 4) if c.face == 'top' else L('a', 3)
    p.cube('crystal', (-7.5, -6, 3.5), (1, 2, 1), paint=gem)
    p.cube('crystal', (-8.5, -4, 2.5), (3, 3, 3), paint=gem)
    p.cube('crystal', (-7.5, -1, 3.5), (1, 2, 1), paint=gem)
    for k, (dx, dy) in enumerate(((-3, -3), (2.5, 0))):
        b = p.bone(f'shard{k}', (-7, -2.5, 4), parent='crystal', detail=True)
        p.cube(b, (-7 + dx - .5, -2.5 + dy, 3.5), (1, 1, 1), paint=lambda c: L('g', 3))
    return p


def grimoire():
    p = Piece('grimoire', 'body')
    p.bone('book', (6.5, 1, 4.5), rot=(0, -22, 8))

    def cover(c):
        if c.face in ('left', 'right'):
            y, z = c.p[1] - 1, c.p[2] - 4.5
            if abs(y) < .6 and abs(z) < 1.6 or abs(z) < .6 and abs(y) < 1.6:
                return L('g', 4)
            if c.u == 0 or c.v == 0 or c.u == c.fw - 1 or c.v == c.fh - 1:
                return L('s', 3)
            return L('p', 3)
        if c.face in ('top', 'bottom') or c.face == 'back':
            return 'W' if c.face != 'back' else L('s', 2)
        return L('p', 2)
    p.cube('book', (5.5, -2, 2), (2, 6, 5), paint=cover)
    return p


def moon_blade():
    p = Piece('moon_blade', 'body')
    p.bone('blade', (0, 6, 2.5), rot=(0, 0, 38))
    n = 15
    cells = [(i, j) for i, j in ring_cells(0, 7.2, n) if math.hypot(i - n / 2 + .5 + 3.2, j - n / 2 + .5) > 6.4]

    def paint(c):
        x, y = c.p[0], c.p[1] - 6
        r = math.hypot(x, y)
        if r > 6.4:
            return L('g', 4) if c.face in ('front', 'back') else L('g', 3)
        return L('p', 4) if c.face == 'top' else L('p', 3)
    for i, j, ln in runs(cells, n):
        p.cube('blade', (i - n / 2, j - n / 2 + 6, 2.5), (ln, 1, 1), paint=paint)
    p.cube('blade', (-5.5, 5, 2.2), (2, 2, 1), paint=flat('s'), inflate=.25)
    p.cube('blade', (-8.5, 5.5, 2.5), (3, 1, 1), paint=lambda c: L('a', 2 + c.u % 2))
    return p


def scarf():
    p = Piece('scarf', 'body')
    p.bone('wrap', (0, 0, 0))

    def knit(c):
        stripe = int(math.floor(c.p[0] + c.p[1] + c.p[2])) % 4 == 0
        base = 's' if stripe else 'p'
        if c.face == 'top':
            return L(base, 4)
        if c.face == 'bottom':
            return L(base, 2)
        return L(base, 3)
    p.cube('wrap', (-4.5, -.5, -3), (9, 2, 1), paint=knit, inflate=.1)
    p.cube('wrap', (-4.5, -.5, 2), (9, 2, 1), paint=knit, inflate=.1)
    p.cube('wrap', (-5, -.5, -2.5), (1, 2, 5), paint=knit, inflate=.1)
    p.cube('wrap', (4, -.5, -2.5), (1, 2, 5), paint=knit, inflate=.1)
    p.cube('wrap', (1, 1, 2.6), (2, 2, 1), paint=knit, inflate=.2)
    p.bone('scarf_a', (2, 2.5, 3.2), parent='wrap', rot=(8, 0, -6))
    p.cube('scarf_a', (1, 2.5, 2.7), (2, 5, 1), paint=knit)
    p.bone('scarf_a_end', (2, 7.5, 3.2), parent='scarf_a', rot=(6, 0, 0), detail=True)
    p.cube('scarf_a_end', (1, 7.5, 2.7), (2, 3, 1), paint=knit)
    p.bone('scarf_b', (2.6, 2.5, 3.3), parent='wrap', rot=(12, 0, 10))
    p.cube('scarf_b', (2.1, 2.5, 2.9), (2, 4, 1), paint=knit, inflate=-.05)
    return p


def rune_band():
    p = Piece('rune_band', 'rightArm')
    p.bone('band', (-1, 8, 0))

    def runes(c):
        if c.face in ('top', 'bottom'):
            return L('p', 2)
        if c.v == 1 and c.u % 2 == 0:
            return L('g', 4)
        return L('p', 3) if c.v == 0 else L('p', 2)
    p.cube('band', (-3.5, 7.5, -2.5), (5, 2, 5), paint=runes, inflate=.05)
    p.cube('band', (-4, 8, -.5), (1, 1, 1), paint=lambda c: L('a', 4) if c.face == 'right' else L('a', 3), inflate=.1)
    return p


def satchel():
    p = Piece('satchel', 'body')
    p.bone('strap_front', (-3.5, 0, -2.2), rot=(0, 0, -34))
    p.cube('strap_front', (-4, 0, -2.6), (1, 14, 1), paint=flat('s', bevel=False), inflate=-.1)
    p.bone('strap_back', (-3.5, 0, 2.2), rot=(0, 0, -34))
    p.cube('strap_back', (-4, 0, 1.6), (1, 14, 1), paint=flat('s', bevel=False), inflate=-.1)
    p.bone('bag', (4.5, 9, 0), rot=(0, 0, -4))

    def bag(c):
        if c.face == 'left' and c.v < 2:
            return L('p', 2) if c.v == 1 else L('p', 4)
        if c.face == 'left' and c.v == 2 and abs(c.u - c.fw / 2 + .5) < 1:
            return L('a', 4)
        return flat('p')(c)
    p.cube('bag', (4.2, 8, -2.5), (2, 4, 5), paint=bag)
    return p


PIECES = [celestial_halo, broken_halo, eclipse_ring, vesper_crown, demon_horns, frost_antlers, witch_hat, headphones,
          visor, round_glasses, phantom_mask,
          lambda: ears('fox_ears', (3, 3, 2, 1), 12), lambda: ears('cat_ears', (3, 2, 1), 20),
          fox_tail, demon_tail, floating_crystal, grimoire, moon_blade, scarf, rune_band, satchel]


if __name__ == '__main__':
    for make in PIECES:
        piece = make()
        n = piece.build()
        print(f'{piece.name:18} {n:4} quads')
