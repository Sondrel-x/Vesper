"""The wardrobe's shapes. See smooth.py for the space and the tools. Bone names match anims/*.json."""
import math
import numpy as np
from smooth import (Sculpt, Piece, Bone, Mat, V, curve, rot, norm, smooth01, CLOTH, MATTE, SATIN, METAL, PEARL, GLOW,
                    GLASS, INK, WHITE)

TAU = math.tau
P_CLOTH, P_SATIN, P_METAL, P_PEARL, P_MATTE = (Mat(0, k) for k in (CLOTH, SATIN, METAL, PEARL, MATTE))
P_LIGHT, P_DARK = Mat(0, CLOTH, 1.25), Mat(0, CLOTH, .72)
S_CLOTH, S_SATIN, S_METAL, S_PEARL = (Mat(1, k) for k in (CLOTH, SATIN, METAL, PEARL))
A_CLOTH, A_SATIN, A_METAL, A_GLASS = Mat(2, CLOTH), Mat(2, SATIN), Mat(2, METAL), Mat(2, GLASS, 1, .62)
LIGHT, DARK, SPARK = Mat(3, GLOW), Mat(3, INK), Mat(WHITE, GLOW)
PIECES = {}


def piece(name, attach, bones=None, parts=(), **kw):
    def wrap(fn):
        PIECES[name] = Piece(attach, fn, bones, parts, **kw)
        return fn
    return wrap


def pair(bone):
    """The mirrored copy of a left-side bone."""
    r = lambda n: n if n is None else n.replace('_l', '_r', 1) if '_l' in n else n
    x, y, z = bone.at
    a, b, c = bone.turn
    return Bone(r(bone.name), r(bone.parent), (-x, y, z), (a, -b, -c))


def both(bones):
    left = [b for b in bones if '_l' in b.name]
    return bones + [pair(b) for b in left]


def names(bones):
    return {b.name: b.name.replace('_l', '_r', 1) for b in bones if '_l' in b.name}


# ================================================================ wings

WING = [Bone('root', None, (0, -3, -2.2)), Bone('wing_l', 'root', (1, -1, -2.6), (0, -38, -8)),
        Bone('wing_l_fore', 'wing_l', (11, -1, -2.6), (0, -12, 0)), Bone('wing_l_hand', 'wing_l_fore', (20, -1, -2.6), (0, -8, 0))]
WINGS = both(WING)
ARM = [(1, -1.5), (4.5, 3.2), (9.5, 7.4), (14.5, 11.2), (19, 12.6), (23, 11.8), (26, 9.2)]


def wing_skin(x):
    """Bend smoothly at the elbow and the wrist."""
    x = float(x)
    if x < 14:
        return 'wing_l', 'wing_l_fore', float(1 - smooth01(x, 7.5, 13.5))
    return 'wing_l_fore', 'wing_l_hand', float(1 - smooth01(x, 16.5, 22.5))


def feather(s, at, angle, length, width, mat, z=0.0, tip=.5, curl=.6, nv=5, wave=0.0, nu=2, part_glow=None):
    """A leaf with a raised spine. at: root on the wing plane, angle: degrees clockwise from straight up."""
    a = math.radians(angle)
    d, w = V(math.sin(a), math.cos(a)), V(math.cos(a), -math.sin(a))
    if width <= 0 or length <= 0:
        return
    skin = wing_skin(at[0] + d[0] * length * .15)

    def fn(u, v):
        k = (u - .5) * 2
        body = np.minimum(1, (v / .22 + .28)) * (1 - np.clip((v - tip) / (1 - tip), 0, 1) ** 2.2) ** .5
        side = k * width * body
        along = length * v
        bend = curl * v ** 2 * length * .06 + wave * np.sin(v * 9) * v
        x = at[0] + d[0] * along + w[0] * (side + bend)
        y = at[1] + d[1] * along + w[1] * (side + bend)
        out = -2.6 + z - .32 * (1 - np.abs(k) ** 1.5) * width * .5 * (1 - v * .4) - .5 * curl * v ** 2
        return np.stack([x, y, out], -1)
    s.surf(fn, nu, nv, mat, least=(2, 2), weights=lambda u, v: [skin] * len(u),
           shade_=lambda u, v: .80 + .2 * np.clip(v * 1.6, 0, 1), flip=True)


def arm(s, mat, r0=1.05, r1=.35, seg=8):
    def w(u, v):
        x = curve(ARM, v)[:, 0]
        return [wing_skin(i) for i in x]
    pts = [(x, y, -2.6) for x, y in ARM]
    # Same tube as Sculpt.tube, with the wing's own skinning.
    n = len(s.patches)
    s.tube(pts, [r0, r0 * .95, r0 * .8, r0 * .75, (r0 + r1) / 2, r1, r1 * .5], mat, 'wing_l', seg=seg, rows=16)
    for p in s.patches[n:]:
        p.bones = [wing_skin(x) for x in p.P[:, 0]]


def feathered(rows, armmat, trim=None, ragged=0.0, tip=.5, wave=0.0, seed=1, light=None):
    """rows: (count, x range on the arm, angle from..to, length keys, width, material, depth)."""
    def build(s):
        rnd = np.random.default_rng(seed)
        jit = rnd.random((8, 40))
        arm(s, armmat)
        for r, (count, (t0, t1), (a0, a1), lengths, width, mat, z, tp) in enumerate(rows):
            n = s.n(count, max(4, count // 2))
            grow = (count / n) ** .85
            for i in range(n):
                k = i / (n - 1)
                j = jit[r, int(round(k * (count - 1)))]
                x, y = curve(ARM, t0 + (t1 - t0) * k)
                ang = a0 + (a1 - a0) * k ** 1.1 + (j - .5) * ragged * 16
                ln = float(curve(lengths, k)) * (1 - ragged * j * .55)
                if ragged and j > .9 and r == 0:
                    continue
                feather(s, (x, y - .2), ang, ln, width * grow, mat, z + .10 * (i % 2), tip=tp, wave=wave,
                        nv=6 if r == 0 else 4)
        if light:
            light(s)
        if trim:
            s.part = 1
            for t, r in ((.14, 1.22), (.36, 1.02), (.55, .92)):
                x, y = curve(ARM, t)
                q = V(*(curve(ARM, t + .03) - curve(ARM, t - .03)), 0)
                m = len(s.patches)
                s.ring((x, y, -2.6), r, .2, trim, 'wing_l', seg=12, side=5, turn=(0, 0, math.degrees(math.atan2(q[1], q[0])) - 90))
                for p in s.patches[m:]:
                    p.bones = [wing_skin(x)] * len(p.P)
            s.part = 0
        s.mirrored(0, names(WING))
    return build


def bird(primary=P_SATIN, tips=None, coverts=Mat(0, SATIN, 1.12), small=Mat(0, SATIN, 1.25), top=.55, long=1.0):
    return [
        (11, (.60, .99), (172, 100), (15.5 * long, 17 * long, 15.5 * long, 10 * long), 1.35, tips or primary, .10, top),
        (10, (.10, .62), (186, 172), (8.5, 11, 13, 15), 1.35, primary, .22, top),
        (12, (.12, .97), (184, 108), (5.5, 7.5, 8.5, 6), 1.15, coverts, -.28, top),
        (13, (.08, .96), (184, 112), (3.2, 4.2, 4.4, 3.2), .95, small, -.62, top)]


def seraph_light(s):
    for i in range(s.n(11, 5)):
        k = i / (s.n(11, 5) - 1)
        x, y = curve(ARM, .60 + .39 * k)
        a = 172 - 72 * k ** 1.1
        ln = float(curve((15.5, 17, 15.5, 10), k))
        d = V(math.sin(math.radians(a)), math.cos(math.radians(a)))
        s.part = 2
        feather(s, V(x, y) + d * ln * .62, a, ln * .33, .62, LIGHT, -.05, tip=.3, nv=3)
        s.part = 0


piece('seraph_wings', 'body', WINGS, ['Gold rings', 'Glowing tips'])(feathered(bird(), P_SATIN, S_METAL, light=seraph_light))
piece('fallen_wings', 'body', WINGS)(feathered(
    bird(tips=Mat(0, CLOTH, .85), coverts=S_CLOTH, small=Mat(1, CLOTH, .8), top=.25, long=1.05), P_CLOTH, ragged=1.0, seed=6))


def flames(s):
    s.part = 1
    n = s.n(9, 5)
    for i in range(n):
        k = i / (n - 1)
        x, y = curve(ARM, .12 + .86 * k)
        feather(s, (x, y - .3), 184 - 80 * k, 7.5 + 3 * math.sin(k * 3), .62, LIGHT, -.75, tip=.1, wave=.5, nv=5)
    s.part = 0


piece('phoenix_wings', 'body', WINGS, ['Flames'])(feathered(
    bird(tips=Mat(0, SATIN, .9), coverts=S_SATIN, small=Mat(1, SATIN, 1.1), top=.12, long=1.12), P_SATIN, ragged=.25, wave=.55, seed=3,
    light=flames))


def membrane(skinmat, bonemat, claw, scallop=.24, holes=0.0, spines=False, seed=2, back=None):
    TIPS = [((13.2, 10.4), (29, 15.5)), ((13.2, 10.4), (29.5, 1)), ((13.2, 10.2), (22.5, -10.5)), ((13, 10), (12.5, -14.5)),
            ((1.2, -1.5), (2.2, -11.5))]
    BOW = [1.6, 1.2, .6, -.3, 0]

    def rib(i, v):
        a, b = V(*TIPS[i][0]), V(*TIPS[i][1])
        d = b - a
        side = V(-d[1], d[0]) / np.linalg.norm(d)
        p = a + d * v[..., None] + side * (np.sin(v * math.pi) * BOW[i])[..., None]
        return np.concatenate([p, np.full(p.shape[:-1] + (1,), -2.6) - (.5 * np.sin(v * math.pi))[..., None]], -1)

    def build(s):
        rnd = np.random.default_rng(seed)
        arm(s, bonemat, 1.0, .5)

        def bend(m):
            for p in s.patches[m:]:
                p.bones = [wing_skin(x) for x in p.P[:, 0]]
        for i in range(4):
            m = len(s.patches)
            tear = rnd.random(9) * holes

            def fn(u, v, i=i, tear=tear):
                edge = 1 - scallop * np.sin(u * math.pi) ** .8 - np.interp(u, np.linspace(0, 1, 9), tear * V(0, 1, .2, 1, .1, .9, .3, 1, 0))
                w = v * edge
                a, b = rib(i, w), rib(i + 1, w)
                if i == 3:             # the last panel runs back to the body along the arm
                    t = curve(ARM, .53 - .53 * u)
                    root = np.concatenate([t, np.full(t.shape[:-1] + (1,), -2.6)], -1)
                    low = rib(3, np.ones_like(u)) * (1 - u[..., None]) + rib(4, np.ones_like(u)) * u[..., None]
                    p = root + (low - root) * w[..., None]
                else:
                    p = a + (b - a) * u[..., None]
                p[..., 2] -= .9 * np.sin(u * math.pi) * np.sin(np.minimum(1, w) * math.pi * .75)
                return p
            s.surf(fn, 8, 8, skinmat, least=(4, 3), flip=True, shade_=lambda u, v: .72 + .28 * np.sin(u * math.pi) ** .5)
            bend(m)
        for i in range(4):
            m = len(s.patches)
            v = np.linspace(0, 1, 5)
            s.tube(rib(i, v), [.46, .38, .3, .2, .05], bonemat, 'wing_l', seg=6, rows=7)
            bend(m)
        m = len(s.patches)
        s.part = 1
        s.tube([(13, 10.6, -2.6), (13.4, 12.6, -2.4), (14.6, 13.8, -1.8)], [.55, .4, .04], claw, 'wing_l', seg=7, rows=5)
        if spines:
            for k in range(s.n(6, 3)):
                t = .1 + .42 * k / (s.n(6, 3) - 1)
                x, y = curve(ARM, t)
                s.tube([(x, y + .5, -2.6), (x - .2, y + 1.5, -2.8), (x + .3, y + 2.3, -3.1)], [.45, .28, .03], claw, 'wing_l', seg=5, rows=3)
        s.part = 0
        bend(m)
        s.mirrored(0, names(WING))
    return build


piece('demon_wings', 'body', WINGS, ['Claws'])(membrane(P_CLOTH, S_SATIN, Mat(1, SATIN, 1.6)))
piece('drake_wings', 'body', WINGS, ['Claws and spines'])(membrane(Mat(0, SATIN), Mat(0, SATIN, .72), A_SATIN, .17, spines=True))
piece('void_wings', 'body', WINGS, ['Claws'])(membrane(P_CLOTH, S_SATIN, S_SATIN, .30, holes=.16, seed=8))


# ================================================================ halos

@piece('celestial_halo', 'head', [Bone('halo', None, (0, 11, 0))], ['Rays', 'Stars'])
def celestial_halo(s):
    s.ring((0, 11, 0), 5.1, (.42, .30), LIGHT, 'halo', 40, 6)
    s.ring((0, 11, 0), 5.75, (.16, .42), S_METAL, 'halo', 40, 6)
    s.part = 1
    for i in range(12):
        a = TAU * i / 12
        big = i % 3 == 0
        d = V(math.sin(a), 0, math.cos(a))
        s.tube([V(0, 11, 0) + d * 5.8, V(0, 11.05, 0) + d * (6.4 + .5 * big), V(0, 11.1, 0) + d * (7.0 + 1.1 * big)],
               [(.42, .16), (.26, .12), .02], S_METAL, 'halo', seg=6, rows=3, up=(0, 1, 0))
    if s.fine():
        s.part = 2
        for i in range(6):
            a = TAU * (i + .5) / 6
            s.gem((6.6 * math.sin(a), 11.0, 6.6 * math.cos(a)), .26, .55, LIGHT, 'halo', 4)
    s.part = 0


HALO = [Bone('halo', None, (0, 11, 0), (12, 0, -14)), Bone('shard', 'halo', (4, 10, -3), (25, 30, 40))]


@piece('broken_halo', 'head', HALO, ['Loose shards'])
def broken_halo(s):
    arcs = [(12, 118), (131, 196), (212, 262), (276, 338)]
    for i, (a, b) in enumerate(arcs):
        r = 5.2 + .12 * (i % 2)
        s.ring((0, 11 + .15 * (i % 3), 0), r, (.62, .5), P_SATIN, 'halo', max(5, (b - a) // 8), 7, arc=(a, b))
        s.ring((0, 11 + .15 * (i % 3), 0), r - .5, (.24, .2), LIGHT, 'halo', max(5, (b - a) // 8), 5, arc=(a + 3, b - 3))
        for e in (a, b):               # broken ends leak light
            t = math.radians(e)
            s.gem((r * math.sin(t), 11 + .15 * (i % 3), r * math.cos(t)), .5, .62, LIGHT, 'halo', 5, turn=(20, e, 70))
    s.part = 1
    s.gem((4.5, 10, -3), .55, 1.0, P_SATIN, 'shard', 5)
    if s.fine():
        s.gem((5.4, 8.9, -3.4), .3, .6, LIGHT, 'shard', 4)
        s.gem((3.7, 12.2, -3.9), .32, .7, P_SATIN, 'shard', 4)
    s.part = 0


@piece('eclipse_ring', 'head', [Bone('ring', None, (0, 4, -5.5))], ['Corona'])
def eclipse_ring(s):
    at, turn = (0, 4, -5.6), (90, 0, 0)
    s.lathe([(.01, .32), (2.4, .30), (4.2, .16), (5.0, -.05), (4.7, -.26), (2.4, -.34), (.01, -.36)][::-1], at, P_SATIN, 'ring', 32, turn, rows=8)
    s.ring(at, 5.45, (.34, .26), LIGHT, 'ring', 44, 6, turn=turn)
    s.ring(at, 6.15, (.17, .3), A_METAL, 'ring', 44, 5, turn=turn)
    s.part = 1
    n = 16
    for i in range(n):
        a = TAU * i / n
        L = (1.9, .9, 1.35, .8)[i % 4]
        d = V(math.sin(a), math.cos(a), 0)
        side = V(math.cos(a), -math.sin(a), 0) * .35
        c = V(*at)
        s.tube([c + d * 6.1, c + d * (6.3 + L * .5) + side * .6, c + d * (6.3 + L) + side * 1.7], [(.36, .16), (.24, .12), .02],
               LIGHT, 'ring', seg=5, rows=3, up=(0, 0, 1))
    s.part = 0


# ================================================================ headwear

@piece('vesper_crown', 'head', [Bone('crown', None, (0, 8, 0))], ['Gems', 'Velvet'])
def vesper_crown(s):
    # A squared ring that follows the head, flaring upward into points.
    def shape(a, r):
        k = (np.abs(np.sin(a)) ** 5 + np.abs(np.cos(a)) ** 5) ** (-1 / 5)
        return r * k

    def band(u, v):
        a = u * TAU
        point = np.abs(((a / TAU * 8) % 1) - .5) * 2         # 0 between points, 1 at a point
        point = 1 - point
        tall = np.where(np.round(a / TAU * 8 - .5) % 2 == 0, 3.9, 2.6)
        up = 7.6 + v * (1.3 + tall * point ** 1.7)
        r = shape(a, 4.72 + .10 * np.sin(v * math.pi) + .55 * v ** 1.6)
        return np.stack([r * np.sin(a), up, r * np.cos(a)], -1)
    s.surf(band, 64, 5, S_METAL, 'crown', True, least=(32, 2))
    s.surf(lambda u, v: band(u, v) * V(.955, 1, .955), 64, 2, Mat(1, METAL, .7), 'crown', True, flip=True, least=(32, 1))
    for y, r, t in ((7.7, 4.82, .24), (8.95, 4.90, .15)):
        s.surf(lambda u, v, y=y, r=r, t=t: np.stack([
            shape(v * TAU, r) * np.sin(v * TAU) * (1 + t * np.cos(-u * TAU) / r), y + t * np.sin(-u * TAU),
            shape(v * TAU, r) * np.cos(v * TAU) * (1 + t * np.cos(-u * TAU) / r)], -1), 6, 40, S_METAL, 'crown', True, least=(4, 16))
    s.part = 1
    for i in range(8):
        a = TAU * (i + .5) / 8
        big = i % 2 == 0
        r = float(shape(np.array(a), 5.28 if big else 5.2)) + .02
        top = 12.75 if big else 11.45
        s.ball((r * 1.045 * math.sin(a), top + .22, r * 1.045 * math.cos(a)), .34 if big else .26, LIGHT, 'crown', 8)
        s.gem((r * .985 * math.sin(a), 9.9, r * .985 * math.cos(a)), .42, .66, Mat(2, GLASS), 'crown', 6)
    s.part = 2
    s.lathe([(4.3, 7.9), (4.5, 9.2), (3.7, 10.5), (2.0, 11.1), (.02, 11.2)], (0, 0, 0), A_CLOTH, 'crown', 20, rows=7)
    s.part = 0


HORN = [Bone('horn_l', None, (3, 7.5, 1.5), (-12, 0, 48)), Bone('horn_l_mid', 'horn_l', (3, 10, 1.5), (-22, 0, -30)),
        Bone('horn_l_tip', 'horn_l_mid', (3, 13, 1.5), (-30, 0, -26))]


@piece('demon_horns', 'head', both(HORN), ['Rings'])
def demon_horns(s):
    path = [(3, 6.6, 1.5), (3, 8.6, 1.5), (3, 10.6, 1.5), (3, 12.8, 1.5), (3, 14.8, 1.5), (3, 17.2, 1.5)]
    chain = [('horn_l', .22), ('horn_l_mid', .52), ('horn_l_tip', .82)]
    ridge = lambda a, v: 1 + .085 * np.sin(v * 58) * (1 - v) ** .6
    s.tube(path, [1.45, 1.32, 1.12, .84, .5, .03], [P_SATIN, S_SATIN], chain, 14, 30, section=ridge, least=(6, 9),
           shade_=lambda u, v: .70 + .3 * smooth01(v, 0, .35), paint=lambda u, v, p: (v > .8).astype(int))
    s.part = 1
    s.ring((3, 8.7, 1.5), 1.42, (.2, .28), S_METAL, 'horn_l', 16, 6)
    s.ring((3, 11.4, 1.5), 1.12, (.17, .22), S_METAL, 'horn_l_mid', 16, 6)
    s.part = 0
    s.mirrored(0, names(HORN))


ANTLER = [Bone('antler_l', None, (2.5, 8, 0), (-6, 0, 24)), Bone('antler_l_beam', 'antler_l', (2, 11, 0), (0, 0, 26)),
          Bone('antler_l_tine', 'antler_l_beam', (2, 13, 0), (-30, 0, -45)), Bone('antler_l_brow', 'antler_l', (2, 10, 0), (-65, 0, -20))]


@piece('frost_antlers', 'head', both(ANTLER), ['Icicles', 'Side points'])
def frost_antlers(s):
    bark = lambda a, v: 1 + .05 * np.sin(3 * a + v * 9)
    s.tube([(2.4, 7.4, 0), (2.2, 9.2, 0), (2, 11, .1), (1.9, 13, 0), (2.4, 15.2, .2), (3.2, 17.4, .5)],
           [.82, .66, .58, .5, .36, .05], P_PEARL, [('antler_l', .25), ('antler_l_beam', .5)], 10, 18, section=bark)
    s.ring((2.4, 7.9, 0), .85, (.24, .26), P_PEARL, 'antler_l', 12, 5)
    s.tube([(2, 12.9, 0), (1.9, 14.4, .1), (1.6, 16.2, .5)], [.42, .32, .04], P_PEARL, 'antler_l_tine', 8, 7)
    s.tube([(2, 9.9, 0), (2, 11.2, .1), (2.2, 12.8, .6)], [.42, .32, .04], P_PEARL, 'antler_l_brow', 8, 7)
    s.part = 2
    s.tube([(2.0, 11.6, 0), (3.6, 12.6, .3), (4.4, 14.4, .9)], [.36, .27, .03], P_PEARL, 'antler_l_beam', 7, 6)
    s.tube([(2.1, 14.2, .1), (.9, 15.2, -.2), (.5, 16.6, -.2)], [.3, .22, .03], P_PEARL, 'antler_l_beam', 7, 5)
    s.part = 1
    for at, bone, h in (((3.2, 17.4, .5), 'antler_l_beam', 1.0), ((1.6, 16.2, .5), 'antler_l_tine', .8), ((2.2, 12.8, .6), 'antler_l_brow', .8)):
        s.gem(at, .34, h, LIGHT, bone, 5)
    if s.fine():
        for x, y, h in ((2.6, 13.4, .9), (2.1, 11.9, .7), (3.1, 15.6, .7)):
            s.gem((x, y - .9, .1), .17, .2, LIGHT, 'antler_l_beam', 4, low=h)
    s.part = 0
    s.mirrored(0, names(ANTLER))


HAT = [Bone('hat', None, (0, 8, 0)), Bone('hat_tip', 'hat', (0, 15, 0), (18, 0, 0)), Bone('hat_point', 'hat_tip', (0, 18, -.5), (30, 0, 0))]


@piece('witch_hat', 'head', HAT, ['Buckle', 'Star charm'])
def witch_hat(s):
    def brim(u, v):
        a = u * TAU
        r = 4.5 + 4.4 * v
        y = 8.7 - .9 * v ** 2 + .85 * v ** 2 * np.sin(2 * a + .6) + .22 * v * np.sin(5 * a)
        return np.stack([r * np.sin(a), y, r * np.cos(a)], -1)
    s.surf(brim, 40, 6, P_CLOTH, 'hat', True, flip=True, least=(14, 2))
    s.surf(lambda u, v: brim(u, v) - V(0, .28, 0), 40, 3, P_DARK, 'hat', True, least=(14, 1))
    s.surf(lambda u, v: brim(v, np.ones_like(u)) + np.stack([.2 * np.cos(-u * TAU) * np.sin(v * TAU), .2 * np.sin(-u * TAU) - .14,
                                                          .2 * np.cos(-u * TAU) * np.cos(v * TAU)], -1), 6, 40, S_CLOTH, 'hat', True, least=(4, 14))
    wrinkle = lambda a, v: 1 + .06 * np.sin(v * 26 + 1.4 * np.sin(a)) * smooth01(v, .25, .5) * (1 - v)
    s.tube([(0, 8.2, 0), (0, 10.4, 0), (0, 13, 0), (0, 15.4, -.1), (0, 17.8, -.4), (.2, 20, -.7), (.5, 22.2, -1.2)],
           [4.75, 4.45, 3.65, 2.75, 1.85, 1.0, .08], P_CLOTH, [('hat', .38), ('hat_tip', .58), ('hat_point', .8)], 26, 24, section=wrinkle,
           least=(10, 8), cap=False)
    s.lathe([(4.9, 8.6), (5.04, 8.75), (4.86, 10.2), (4.62, 10.35)], (0, 0, 0), S_CLOTH, 'hat', 26, rows=3, least=(10, 1))
    s.part = 1
    for a, b in (((-1.15, 8.75), (1.15, 8.75)), ((1.15, 8.75), (1.15, 10.45)), ((1.15, 10.45), (-1.15, 10.45)), ((-1.15, 10.45), (-1.15, 8.75))):
        s.tube([(*a, 4.95), ((a[0] + b[0]) / 2, (a[1] + b[1]) / 2, 4.98), (*b, 4.95)], [.24, .24, .24], LIGHT, 'hat', 6, 2)
    s.part = 2
    s.tube([(.5, 22, -1.2), (.7, 21.2, -1.9), (.6, 20.3, -2.1)], [.06, .06, .06], S_CLOTH, 'hat_point', 4, 3)
    s.gem((.6, 19.7, -2.1), .5, .7, LIGHT, 'hat_point', 5)
    s.part = 0


@piece('headphones', 'head', [Bone('band', None, (0, 8, 0))], ['Microphone', 'Light rings'])
def headphones(s):
    band = [(5.0, 4.6, 0), (5.35, 6.6, 0), (4.9, 8.6, 0), (2.9, 9.75, 0), (0, 10.1, 0), (-2.9, 9.75, 0), (-4.9, 8.6, 0), (-5.35, 6.6, 0), (-5.0, 4.6, 0)]
    s.tube(band, [(1.0, .30)] * 9, P_SATIN, 'band', 10, 28, up=(0, 0, 1), section=lambda a, v: 1)
    s.tube([(x * .93, y - .42, z) for x, y, z in band[2:7]], [(.8, .34), (.95, .42), (1.0, .45), (.95, .42), (.8, .34)], S_CLOTH, 'band', 10, 14, up=(0, 0, 1))
    n = len(s.patches)
    t = (0, 0, -90)                    # +y of the lathe points outward on the left
    s.lathe([(.01, -.55), (1.9, -.6), (2.45, -.2), (2.45, .35), (1.95, .7)], (4.75, 3.7, 0), S_CLOTH, 'band', 22, t, rows=7)
    s.lathe([(2.2, .45), (2.35, .9), (2.0, 1.45), (1.25, 1.62), (.01, 1.66)], (4.75, 3.7, 0), P_SATIN, 'band', 22, t, rows=7)
    s.part = 2
    s.ring((6.28, 3.7, 0), 1.62, .15, LIGHT, 'band', 24, 5, turn=t)
    s.part = 0
    s.ball((6.42, 3.7, 0), (.14, .62, .62), S_METAL, 'band', 10)
    s.mirrored(n, {})
    s.part = 1
    s.tube([(5.6, 2.4, 1.2), (5.7, 1.0, 3.2), (4.6, .55, 4.9), (2.9, .9, 5.4)], [.17, .15, .14, .14], S_METAL, 'band', 6, 12)
    s.ball((2.6, .95, 5.45), (.62, .42, .42), P_SATIN, 'band', 10)
    s.part = 0


# ================================================================ face

@piece('visor', 'head', [Bone('visor', None, (0, 4, 0))], ['Side fins'])
def visor(s):
    def front(d, y0, y1, w=4.75, wrap=1.0):
        def fn(u, v):
            a = (u - .5) * math.pi * wrap
            k = (np.abs(np.sin(a)) ** 4 + np.abs(np.cos(a)) ** 4) ** (-1 / 4)
            dip = .55 * np.exp(-(a / .28) ** 2) * (1 - v)
            y = y0 + (y1 - y0) * v + dip - .10 * np.abs(a) * (1 - v)
            bulge = d + .28 * np.sin(v * math.pi)
            return np.stack([(w + bulge) * k * np.sin(a), y, (w + bulge) * k * np.cos(a) - .25], -1)
        return fn
    s.surf(front(.05, 2.9, 6.2), 28, 6, P_SATIN, 'visor', least=(12, 2))
    s.surf(front(.12, 3.45, 5.75, wrap=.80), 26, 4, LIGHT, 'visor', least=(12, 2))
    s.surf(front(.27, 4.75, 5.0, wrap=.76), 22, 1, SPARK, 'visor', least=(8, 1))
    f = front(.10, 2.9, 6.2)
    for v in (0, 1):
        pts = [f(np.array([[u]]), np.array([[float(v)]]))[0, 0] for u in np.linspace(0, 1, 13)]
        s.tube(pts, [.2, .24, .2], P_METAL, 'visor', 6, 24)
    n = len(s.patches)
    s.tube([(4.9, 4.6, .4), (4.85, 4.7, -2), (4.6, 4.7, -4.4)], [(.2, .75), (.2, .6), (.18, .4)], P_METAL, 'visor', 8, 6, up=(1, 0, 0))
    s.part = 1
    s.tube([(5.1, 5.0, .3), (5.6, 6.3, -1.6), (5.7, 7.6, -3.8)], [(.16, .7), (.14, .5), .03], P_METAL, 'visor', 7, 6, up=(1, 0, 0))
    s.ball((5.25, 4.7, -.4), (.18, .4, .4), LIGHT, 'visor', 8)
    s.part = 0
    s.mirrored(n, {})


@piece('round_glasses', 'head', [Bone('glasses', None, (0, 4, 4))], ['Chain'])
def round_glasses(s):
    t = (90, 0, 0)
    n = len(s.patches)
    s.ring((2.05, 4, 4.75), 1.62, .15, S_METAL, 'glasses', 30, 6, turn=t)
    s.lathe([(.01, .14), (.9, .10), (1.6, 0)][::-1], (2.05, 4, 4.75), Mat(2, GLASS, 1, .42), 'glasses', 24, t, rows=3)
    s.tube([(3.65, 4.3, 4.7), (4.45, 4.5, 4.4), (4.55, 4.5, 2), (4.55, 4.4, -.6), (4.5, 3.6, -1.7)], [.13, .13, .12, .12, .16], S_METAL, 'glasses', 6, 16)
    s.part = 1
    s.tube([(4.5, 3.6, -1.7), (4.8, 1.2, -2.3), (4.0, -.2, -3.6), (2, -.6, -4.5), (0, -.7, -4.8)], [.07] * 5, S_METAL, 'glasses', 4, 14)
    s.part = 0
    s.mirrored(n, {})
    s.tube([(-.5, 4.35, 4.75), (0, 4.75, 4.95), (.5, 4.35, 4.75)], [.13, .14, .13], S_METAL, 'glasses', 6, 6)


@piece('phantom_mask', 'head', [Bone('mask', None, (0, 4, 4))], ['Tear marks'])
def phantom_mask(s):
    shell = Mat(0, PEARL, 1, .93)

    def face(d):
        def fn(u, v):
            x, y = (u - .5) * 2, (v - .5) * 2
            wide = 4.25 * (1 - .42 * np.clip(-y, 0, 1) ** 2.2) * (1 - .10 * np.clip(y, 0, 1) ** 4)
            z = 4.45 + d + .95 * (1 - np.abs(x) ** 2.4) * (1 - .35 * y ** 2)
            z = z + .55 * np.exp(-(x / .13) ** 2 - ((y + .02) / .34) ** 2)          # nose
            for ex in (-.42, .42):
                z = z - .55 * np.exp(-((x - ex) / .20) ** 2 - ((y - .14) / .17) ** 2)   # eye sockets
                z = z + .20 * np.exp(-((x - ex) / .26) ** 2 - ((y - .42) / .10) ** 2)   # brow
            z = z - .12 * np.exp(-(x / .22) ** 2 - ((y + .52) / .06) ** 2)            # mouth line
            return np.stack([x * wide, 4 + y * 4.2, z], -1)
        return fn
    s.surf(face(0), 26, 26, shell, 'mask', least=(10, 10))
    s.surf(face(-.35), 8, 8, Mat(0, INK), 'mask', flip=True, least=(4, 4))
    for sx in (-1, 1):
        s.ball((sx * 1.78, 4.55, 5.02), (.92, .46, .30), Mat(0, INK), 'mask', 12, turn=(0, sx * 9, sx * 9))
        s.ball((sx * 1.78, 4.55, 5.16), (.62, .25, .24), LIGHT, 'mask', 12, turn=(0, sx * 9, sx * 9))
    s.part = 1
    for sx in (-1, 1):
        s.tube([(sx * 1.85, 3.7, 5.46), (sx * 1.95, 2.7, 5.48), (sx * 1.8, 1.7, 5.18)], [.17, .12, .02], LIGHT, 'mask', 5, 5)
    s.part = 0


# ================================================================ ears and tails

def ear(h, w, bend, inner, tuft):
    def build(s):
        def cup(d, k, y0=0.0):
            def fn(u, v):
                a = (u - .5) * math.pi * 1.15
                r = w * k * (1 - v ** 1.5) ** .85 * (1 + .12 * np.sin(v * math.pi))
                x = 3 + r * np.sin(a) + bend * v ** 2
                z = 1.0 - d + r * .55 * (1 - np.cos(a)) * 1.0 - .4 * v
                return np.stack([x, 7.5 + y0 + (h + .4) * k * v, z], -1)
            return fn
        s.surf(cup(.55, 1), 12, 9, P_CLOTH, 'ear_l', flip=True, least=(5, 3), shade_=lambda u, v: .82 + .18 * v)
        s.surf(cup(.05, .97), 12, 9, P_LIGHT, 'ear_l', least=(5, 3))
        f, g = cup(.55, 1), cup(.05, .97)
        for e in (0., 1.):             # join the back and the front along the rim
            s.surf(lambda u, v, e=e: f(np.full_like(u, e), v) * (1 - u[..., None]) + g(np.full_like(u, e), v) * u[..., None],
                   1, 9, P_CLOTH, 'ear_l', flip=e == 0, least=(1, 3))
        s.surf(lambda u, v: cup(-.10, .74, .5)(u, v), 8, 6, inner, 'ear_l', least=(4, 3), shade_=lambda u, v: .7 + .3 * v)
        s.part = 1
        for i, x in enumerate((-.55, 0, .5)):
            s.tube([(3 + x, 7.7, 1.0), (3 + x * 1.1, 8.9, 1.35), (3 + x * .7, 10.0 + tuft * .3, 1.3)], [.3, .24, .02], S_CLOTH, 'ear_l', 5, 4)
        s.part = 0
        s.mirrored(0, {'ear_l': 'ear_r'})
    return build


piece('fox_ears', 'head', both([Bone('ear_l', None, (3, 8, 1), (-6, 0, 12))]), ['Fluff'])(ear(4.6, 1.75, .35, S_CLOTH, 1))
piece('cat_ears', 'head', both([Bone('ear_l', None, (3, 8, 1), (-6, 0, 20))]), ['Fluff'])(ear(3.3, 1.75, .15, S_CLOTH, 0))

TAIL = [Bone('tail0', None, (0, -10.5, -2), (-55, 0, 0)), Bone('tail1', 'tail0', (0, -10.5, -5), (18, 0, 0)),
        Bone('tail2', 'tail1', (0, -10.5, -8.5), (24, 0, 0)), Bone('tail3', 'tail2', (0, -10.5, -12), (26, 0, 0))]


@piece('fox_tail', 'body', TAIL)
def fox_tail(s):
    fur = lambda a, v: 1 + (.07 * np.sin(7 * a + 13 * v) + .04 * np.sin(4 * a - 21 * v)) * smooth01(v, .1, .4)
    s.tube([(0, -10.5, z) for z in (-1.4, -3.5, -6, -9, -12, -15, -17.6)], [.75, 1.05, 1.75, 2.35, 2.3, 1.45, .04],
           [P_CLOTH, S_CLOTH], [('tail0', .12), ('tail1', .34), ('tail2', .58), ('tail3', .82)], 18, 26, up=(0, 1, 0), section=fur,
           least=(7, 9), paint=lambda u, v, p: (v + .05 * np.sin(u * TAU * 5) > .74).astype(int))


DTAIL = [Bone('dtail0', None, (0, -10.5, -2), (-40, 0, 0)), Bone('dtail1', 'dtail0', (0, -10.5, -6), (14, 0, 0)),
         Bone('dtail2', 'dtail1', (0, -10.5, -9), (18, 0, 0)), Bone('dtail3', 'dtail2', (0, -10.5, -12), (22, 0, 0)),
         Bone('spade', 'dtail3', (0, -10.5, -15))]


@piece('demon_tail', 'body', DTAIL, ['Barbs'])
def demon_tail(s):
    s.tube([(0, -10.5, z) for z in (-1.5, -4, -7, -10, -13, -15.6)], [.85, .7, .56, .46, .38, .3], P_SATIN,
           [('dtail0', .15), ('dtail1', .4), ('dtail2', .62), ('dtail3', .85)], 10, 24, up=(0, 1, 0), least=(5, 8),
           section=lambda a, v: 1 + .05 * np.sin(v * 70))

    def leaf(k, d):
        def fn(u, v):
            x = (u - .5) * 2
            w = k * 1.9 * np.sin(np.clip(v, 0, 1) ** .62 * math.pi) ** .9
            lift = d * (1 - np.abs(x) ** 1.6) * np.sin(v * math.pi) ** .6
            return np.stack([x * w, -10.5 + lift, -15.2 - 3.7 * k * v + 1.1 * np.abs(x) * (1 - v) * k], -1)
        return fn
    s.surf(leaf(1, .5), 8, 8, S_SATIN, 'spade', flip=True, least=(4, 4))
    s.surf(leaf(1, -.5), 8, 8, S_SATIN, 'spade', least=(4, 4))
    s.surf(lambda u, v: leaf(.45, .62)(u, v) + V(0, 0, -.8), 4, 5, LIGHT, 'spade', flip=True, least=(2, 3))
    s.surf(lambda u, v: leaf(.45, -.62)(u, v) + V(0, 0, -.8), 4, 5, LIGHT, 'spade', least=(2, 3))
    s.part = 1
    if s.fine():
        for z, b in ((-7, 'dtail1'), (-10, 'dtail2'), (-13, 'dtail3')):
            s.tube([(0, -10, z), (0, -9.3, z - .5), (0, -8.9, z - 1.2)], [.26, .17, .02], S_SATIN, b, 5, 3)
    s.part = 0


# ================================================================ back

CRYSTAL = [Bone('crystal', None, (-7, 2, -4), (0, 45, 0)), Bone('shard0', 'crystal', (-7, 2.5, -4)), Bone('shard1', 'crystal', (-7, 2.5, -4))]


@piece('floating_crystal', 'body', CRYSTAL, ['Orbiting shards', 'Ring'])
def floating_crystal(s):
    s.gem((-7, 2.4, -4), 1.75, 4.1, Mat(2, GLASS, 1, .72), 'crystal', 6, low=3.6)
    s.gem((-7, 2.4, -4), .8, 2.5, LIGHT, 'crystal', 5, low=2.1)
    s.part = 1
    for i, (r, y, b, k) in enumerate(((3.1, 1.6, 'shard0', 1), (3.0, 3.6, 'shard1', .8), (3.3, 2.8, 'shard0', .6), (3.2, .4, 'shard1', .7))):
        a = i * 1.7 + .4
        s.gem((-7 + r * math.sin(a), y, -4 + r * math.cos(a)), .42 * k, 1.05 * k, A_SATIN if i % 2 else LIGHT, b, 5, turn=(15 * i, 0, 14))
    s.part = 2
    s.ring((-7, 2.0, -4), 2.55, (.13, .11), LIGHT, 'shard0', 32, 5, turn=(14, 0, 10))
    s.part = 0


@piece('grimoire', 'body', [Bone('book', None, (6.5, -1, -4.5), (0, -22, 8))], ['Clasps', 'Ribbon'])
def grimoire(s):
    # The book stands with its spine towards the player's back and the cover facing out.
    c = V(6.6, -1, -4.8)
    s.ball(c, (.86, 2.95, 2.35), Mat(1, MATTE, 1.35), 'book', 20, 10, power=7)
    for sx in (-1, 1):
        s.ball(c + V(sx * .98, 0, 0), (.24, 3.35, 2.75), P_SATIN, 'book', 20, 10, power=6)
        s.ring(c + V(sx * 1.24, 0, 0), 1.35, .13, S_METAL, 'book', 26, 5, turn=(0, 0, 90))
        s.gem(c + V(sx * 1.24, 0, 0), .55, .75, LIGHT, 'book', 4)
        for y in (-1, 1):
            for z in (-1, 1):
                s.ball(c + V(sx * 1.1, y * 2.85, z * 2.3), (.30, .55, .5), S_METAL, 'book', 8, power=3)
    s.tube([c + V(0, y, 2.45) for y in (-3.3, 0, 3.3)], [(1.12, .5)] * 3, P_SATIN, 'book', 12, 4, up=(1, 0, 0))
    for y in (-2, 0, 2):
        s.ring(c + V(0, y, 2.45), (1.16, .56), (.14, .2), S_METAL, 'book', 14, 5)
    s.part = 1
    for y in (-1.5, 1.5):
        s.tube([c + V(-1.25, y, -2.2), c + V(0, y, -2.95), c + V(1.25, y, -2.2)], [(.36, .13)] * 3, S_METAL, 'book', 7, 7, up=(0, 1, 0))
    s.part = 2
    s.surf(lambda u, v: np.stack([c[0] + (u - .5) * .75, c[1] - 2.8 - 3.1 * v, c[2] - .6 - .5 * np.sin(v * 5)], -1), 2, 7, LIGHT, 'book', least=(1, 3))
    s.part = 0


@piece('moon_blade', 'body', [Bone('blade', None, (0, -6, -2.5), (0, 0, 38))], ['Tassel', 'Moon stone'])
def moon_blade(s):
    z = -3.2
    # Crescent edge: an arc whose inner side bites back into the disc.
    def side(d):
        def fn(u, v):
            a = math.radians(-125) + math.radians(250) * v
            outer = 6.6
            inner = outer - 2.5 * np.sin(v * math.pi) ** .8
            r = inner + (outer - inner) * u
            t = d * (1 - np.abs(2 * np.clip(u * .8, 0, 1) - .55) ** 1.4) * np.sin(v * math.pi) ** .5
            return np.stack([r * np.sin(a), -6 + r * np.cos(a) - 1.2, z + t], -1)
        return fn
    s.surf(side(.34), 5, 34, P_METAL, 'blade', flip=True, least=(3, 10))
    s.surf(side(-.34), 5, 34, P_METAL, 'blade', least=(3, 10))
    s.surf(lambda u, v: side(0)(1.0 + .05 * (u - .5), v) + np.stack([0 * u, 0 * u, .16 * np.cos(u * math.pi)], -1), 2, 34, LIGHT, 'blade', least=(1, 10))
    s.tube([(0, .2, z), (0, -6, z), (0, -13.6, z)], [(.42, .42), (.46, .46), (.42, .42)], S_CLOTH, 'blade', 10, 26, section=lambda a, v: 1 + .10 * np.sin(v * 95 + a),
           least=(5, 6))
    for y in (-.4, -12.9):
        s.ring((0, y, z), .56, (.2, .3), A_METAL, 'blade', 14, 6)
    s.ball((0, -14.0, z), .62, A_METAL, 'blade', 12)
    s.part = 2
    s.ball((0, .9, z), .95, LIGHT, 'blade', 14)
    s.ring((0, .9, z), 1.12, .18, A_METAL, 'blade', 20, 5, turn=(90, 0, 0))
    s.part = 1
    s.tube([(0, -14.3, z), (.35, -15.6, z), (.1, -17.4, z)], [.12, .46, .22], A_CLOTH, 'blade', 8, 7, section=lambda a, v: 1 + .15 * np.sin(6 * a))
    s.part = 0


@piece('satchel', 'body', [Bone('strap', None, (0, 0, 0)), Bone('bag', None, (4.6, -9, 0), (0, 0, 4))], ['Charm', 'Side pocket'])
def satchel(s):
    strap = [(-3.6, .28, 0), (-3.1, -.3, 2.3), (0, -4.6, 2.42), (3.3, -8.4, 2.36), (4.8, -9.2, 1.2), (4.8, -9.2, -1.2), (3.3, -8.4, -2.36),
             (0, -4.6, -2.42), (-3.1, -.3, -2.3)]
    n = len(s.patches)
    s.tube(strap, [(.62, .16)] * 10, S_CLOTH, 'strap', 8, 44, closed=True, up=(1, 1.1, 0), least=(4, 16))
    c = V(5.75, -10, 0)
    s.ball(c, (1.25, 2.5, 3.1), P_SATIN, 'bag', 22, 12, power=4.5)

    def flap(u, v):
        a = (u - .5) * 2
        drop = 3.1 * v * (1 - .22 * np.abs(a) ** 3)
        out = 1.42 * smooth01(v, 0, .45) + .14 * np.sin(v * math.pi)
        return np.stack([c[0] - .35 + out + .02, c[1] + 2.62 - drop * smooth01(v, .12, .9), c[2] + a * 3.22 * (1 - .06 * v)], -1)
    s.surf(flap, 12, 9, Mat(0, SATIN, 1.12), 'bag', flip=True, least=(5, 3))
    s.surf(lambda u, v: flap(v, np.ones_like(u)) + np.stack([.13 * np.cos(-u * TAU), .13 * np.sin(-u * TAU), 0 * u], -1), 5, 14, S_CLOTH, 'bag', True, least=(4, 5))
    s.ball(c + V(1.45, -.35, 0), (.24, .55, .5), A_METAL, 'bag', 10, power=3)
    for zz in (-1, 1):
        s.ring((4.9, -8.0, zz * 2.0), .5, .13, A_METAL, 'bag', 14, 5, turn=(0, 0, 90))
    s.part = 2
    s.ball(c + V(.3, -.7, 3.2), (.8, 1.35, .55), Mat(0, SATIN, .85), 'bag', 14, 8, power=4)
    s.part = 1
    if s.fine():
        s.tube([c + V(1.3, 1.6, -2.6), c + V(1.7, .4, -2.8), c + V(1.6, -.6, -2.8)], [.06] * 3, S_CLOTH, 'bag', 4, 3)
        s.gem(c + V(1.6, -1.2, -2.8), .34, .55, A_METAL, 'bag', 6)
    s.part = 0


# ================================================================ neck and wrist

SCARF = [Bone('wrap', None, (0, 0, 0)), Bone('scarf_a', 'wrap', (2, -2, -3.2), (8, 0, 6)), Bone('scarf_a_end', 'scarf_a', (2, -7, -3.2), (6, 0, 0)),
         Bone('scarf_b', 'wrap', (2.6, -2, -3.3), (12, 0, -10)), Bone('scarf_b_end', 'scarf_b', (3, -6, -3.4), (6, 0, 0))]


@piece('scarf', 'body', SCARF, ['Fringe', 'Second end'])
def scarf(s):
    knit = lambda a, v: 1 + .035 * np.sin(v * 120) + .05 * np.sin(2 * a + v * 9)
    stripe = lambda k: (lambda u, v, p: ((v * k) % 1 > .62).astype(int))
    for y, r, t, tilt in ((-.35, 4.55, .98, 4), (-1.55, 4.75, .92, -5)):
        s.ring((0, y, 0), (r, r * .72), (t * .82, t * .8), P_CLOTH if y > -1 else P_LIGHT, 'wrap', 34, 9, turn=(tilt, 0, tilt * .7),
               wave=lambda a: .16 * np.sin(3 * a))
    s.ball((2.2, -1.5, -3.55), (1.25, 1.2, .85), P_CLOTH, 'wrap', 12)

    def tail(x, top, length, width, chain, z):
        def fn(sgn):
            def f(u, v):
                a = (u - .5) * 2
                return np.stack([x + a * width * (1 + .15 * v) + .25 * np.sin(v * 4), top - length * v,
                                 z - .35 * np.sin(v * 5) - sgn * .26 * (1 - a ** 4) - .22 * np.sin(a * 5) * v], -1)
            return f
        for sgn in (1, -1):
            s.surf(fn(sgn), 7, 16, [P_CLOTH, S_CLOTH], chain, flip=sgn > 0, least=(3, 5), paint=stripe(3.4))
        if s.fine():
            part, s.part = s.part, s.part or 1
            for i in range(6):
                a = -.85 + 1.7 * i / 5
                p = fn(0)(np.array([[.5 + a / 2]]), np.array([[1.]]))[0, 0]
                s.tube([p, p + V(.05, -.6, -.05), p + V(.02 * i, -1.25, .05)], [.17, .15, .08], S_CLOTH, chain[-1][0], 5, 2)
            s.part = part
    tail(2, -2.1, 8.6, 1.25, [('scarf_a', .35), ('scarf_a_end', .75)], -3.55)
    s.part = 2
    tail(3.1, -2.1, 6.2, 1.15, [('scarf_b', .35), ('scarf_b_end', .8)], -3.95)
    s.part = 0


@piece('rune_band', 'rightArm', [Bone('band', None, (-1, -8, 0))], ['Crystal', 'Runes'])
def rune_band(s):
    def tube(r, y0, y1, bulge):
        def fn(u, v):
            a = u * TAU
            k = (np.abs(np.sin(a)) ** 6 + np.abs(np.cos(a)) ** 6) ** (-1 / 6)
            q = (r + bulge * np.sin(v * math.pi)) * k
            return np.stack([-1 + q * np.sin(a), y0 + (y1 - y0) * v, q * np.cos(a)], -1)
        return fn
    s.surf(tube(2.2, -9.7, -6.4, .28), 32, 6, P_SATIN, 'band', True, least=(12, 2))
    for y in (-9.7, -6.4):
        f = tube(2.32, y, y, 0)
        s.surf(lambda u, v, f=f: f(v, 0 * u) + np.stack([.22 * np.cos(-u * TAU) * np.sin(v * TAU), .24 * np.sin(-u * TAU),
                                                       .22 * np.cos(-u * TAU) * np.cos(v * TAU)], -1), 6, 32, A_METAL, 'band', True, least=(4, 12))
    s.part = 1
    s.ball((-3.72, -8.05, 0), (.34, 1.0, 1.0), A_METAL, 'band', 16, power=2.4)
    s.gem((-3.98, -8.05, 0), .62, .8, LIGHT, 'band', 6)
    s.part = 2
    f = tube(2.52, -8.75, -7.35, .06)
    for i in range(10 if s.fine() else 5):
        c = (i + .5) / (10 if s.fine() else 5)
        if abs(((c - .75 + .5) % 1) - .5) < .09:
            continue                   # leave room for the crystal
        lean = .018 * (-1) ** i
        s.surf(lambda u, v, c=c, lean=lean: f(c + (u - .5) * .022 + lean * (v - .5) * 2, v), 1, 3, LIGHT, 'band', least=(1, 1))
        if i % 2 and s.fine():
            s.surf(lambda u, v, c=c: f(c + (u - .5) * .06, .42 + .16 * v), 1, 1, LIGHT, 'band', least=(1, 1))
    s.part = 0


# ================================================================ companions

# Bones only turn, so a pivot far to the side makes the whole ghost rise and sink.
GO = V(-11.5, 6.5, -1.5)               # hovers beside the head, clear of the shoulder
GHOST = [Bone('g_float', None, (30, 6, -1.5)), Bone('g_body', 'g_float', tuple(GO + V(0, -2, 0))),
         Bone('g_hood', 'g_body', tuple(GO + V(0, -1.6, 0))), Bone('g_tip', 'g_hood', tuple(GO + V(0, 1.2, -2.6))),
         Bone('g_robe', 'g_body', tuple(GO + V(0, -4.2, 0))), Bone('g_hem', 'g_robe', tuple(GO + V(0, -6.6, -.6))),
         Bone('g_arm', 'g_body', tuple(GO + V(-1.8, -3, .3))), Bone('g_lantern', 'g_arm', tuple(GO + V(-2.7, -3.9, 3.5))),
         Bone('g_motes', 'g_body', tuple(GO + V(0, -5, 0)))]


@piece('lantern_ghost', 'body', GHOST, ['Lantern', 'Embers', 'Bell'], budget=(5200, 1500, 460))
def lantern_ghost(s):
    s.xf = (np.eye(3), GO)
    spine = [(0, 0, 2.35), (0, .15, 1.0), (0, .45, -.7), (0, 1.05, -2.3), (0, 1.35, -3.6), (0, .75, -4.7), (0, -.45, -5.2)]
    rad = [(2.25, 2.45), (2.85, 2.9), (2.75, 2.75), (1.75, 1.8), (.95, .95), (.5, .5), (.05, .05)]

    def hood(k, lim=1.0):
        def fn(u, v):
            a, t = u * TAU, v * lim
            c, r = curve(spine, t), curve(rad, t)
            d = norm(curve(spine, np.minimum(t + .01, 1)) - curve(spine, np.maximum(t - .01, 0)))
            up = np.stack([0 * t, -d[..., 2], d[..., 1]], -1)
            peak = 1 + .22 * np.exp(-(((a - math.pi / 2 + math.pi) % TAU - math.pi) / .42) ** 2) * np.maximum(0, 1 - t * 2.2)
            fold = 1 + .025 * np.sin(5 * a + 9 * t) * np.sin(math.pi * np.minimum(1, t * 1.4))
            p = c + np.stack([r[..., 0] * np.cos(a) * fold * k, 0 * a, 0 * a], -1) + up * (r[..., 1] * np.sin(a) * peak * fold * k)[..., None]
            p[..., 2] += .55 * np.maximum(0, np.sin(a)) ** 2 * np.maximum(0, 1 - t * 4)
            return p
        return fn
    s.surf(hood(1), 34, 20, P_CLOTH, [('g_hood', .45), ('g_tip', .8)], True, flip=True, least=(10, 6))
    s.surf(hood(.93, .5), 20, 5, DARK, 'g_hood', True, least=(8, 2))
    rim = hood(1)
    s.surf(lambda u, v: rim(v, 0 * u) + (.16 * np.cos(-u * TAU))[..., None] * norm(rim(v, 0 * u) - V(0, 0, 2.4)) + np.stack([0 * u, 0 * u, .16 * np.sin(-u * TAU)], -1),
           6, 40, S_METAL, 'g_hood', True, flip=True, least=(4, 14))
    s.keep = True                      # the face and the lantern make it a ghost, also far away
    s.ball((0, -.05, .35), (2.2, 2.25, 1.7), DARK, 'g_hood', 16)
    for x in (-1, 1):
        s.ball((x * .82, 0, 1.98), (.38, .58, .18), LIGHT, 'g_hood', 12, turn=(4, x * 20, 0))
        if s.fine():
            s.ball((x * .82 + .12, .22, 2.15), (.09, .13, .06), SPARK, 'g_hood', 6)
    s.keep = False
    s.part = 3
    s.ball((0, -.75, -5.2), .36, S_METAL, 'g_tip', 12)
    s.part = 0

    tears = V(1.5, 3.3, 1.9, 4.1, 1.4, 3.0, 2.2, 4.6, 1.7, 3.6, 2.4)
    rr = [1.15, 1.75, 1.8, 2.0, 2.35, 2.55, 2.35, 1.9]

    def robe(k):
        def fn(u, v):
            a = u * TAU
            x = (u * 11) % 11
            i = np.minimum(x.astype(int), 10)
            f = np.abs((x - i) * 2 - 1)
            hem = -5.2 - tears[i] * (1 - f ** 1.5)
            y = -2 + (hem + 2) * v
            d = np.clip((-2 - y) / 7.5, 0, 1)
            r = curve(rr, d) * (1 + .11 * np.minimum(1, d * 1.6) * np.sin(11 * a + 1.1) + .04 * d * np.sin(5 * a + 2)) * k
            return np.stack([r * np.cos(a) + .25 * d * d * np.sin(1.5 * y), y, r * .92 * np.sin(a) - 1.5 * d ** 2.2], -1)
        return fn
    chain = [('g_body', .12), ('g_robe', .45), ('g_hem', .85)]
    s.surf(robe(1), 88, 14, P_CLOTH, chain, True, least=(33, 4))
    s.surf(robe(.93), 66, 6, DARK, chain, True, flip=True, least=(22, 2))

    def mantle(u, v):
        a = u * TAU
        r = curve([1.35, 2.15, 2.6, 2.75], v) * (1 + .05 * v * np.sin(8 * a))
        return np.stack([r * 1.06 * np.cos(a), -1.95 - 1.75 * v ** 1.15 - .38 * v ** 3 * np.abs(np.sin(4 * a)), r * .92 * np.sin(a)], -1)
    s.surf(mantle, 48, 6, P_LIGHT, 'g_body', True, least=(16, 2))
    s.surf(lambda u, v: mantle(v, np.ones_like(u)) + np.stack([.09 * np.cos(-u * TAU) * np.cos(v * TAU), .09 * np.sin(-u * TAU),
                                                             .09 * np.cos(-u * TAU) * np.sin(v * TAU)], -1), 5, 48, S_METAL, 'g_body', True, flip=True, least=(4, 16))
    s.ball((0, -2.75, 2.42), (.5, .5, .2), S_METAL, 'g_body', 12)
    s.ball((0, -2.75, 2.56), (.29, .29, .16), LIGHT, 'g_body', 10)

    def sleeve(path, bone):
        r = [.55, .62, .72, 1.05]
        s.tube(path, r, P_CLOTH, bone, 14, 10, cap=False, least=(6, 3))
        d = norm(V(*path[-1]) - V(*path[-2]))
        s.ball(V(*path[-1]) - d * .12, (.86, .86, .86), DARK, bone, 10, least=(5, 3))
        x = norm(np.cross(V(0, 1, 0), d)); y = np.cross(d, x)
        s.surf(lambda u, v: V(*path[-1]) + (x * np.cos(v * TAU)[..., None] + y * np.sin(v * TAU)[..., None]) * (1.03 + .10 * np.cos(-u * TAU))[..., None]
               + d * (.10 * np.sin(-u * TAU))[..., None], 5, 20, S_METAL, bone, True, flip=True, least=(4, 8))
    sleeve([(-1.8, -3, .3), (-2.5, -3.7, 1.0), (-2.75, -3.95, 2.0), (-2.7, -3.75, 3.0)], 'g_arm')
    sleeve([(1.8, -3, .2), (2.6, -3.8, .5), (3.1, -4.4, 1.0), (3.5, -4.75, 1.6)], 'g_body')
    s.ball((-2.7, -3.85, 3.35), (.42, .4, .5), LIGHT, 'g_arm', 10)
    s.ball((3.65, -4.9, 1.85), (.38, .42, .42), LIGHT, 'g_body', 10)

    L = V(-2.7, -6.6, 3.55)
    s.part = 1
    s.ring(L + V(0, 2.45, 0), .55, .08, S_METAL, 'g_lantern', 16, 5, turn=(90, 0, 0))
    s.lathe([(1.0, .9), (1.06, 1.05), (.66, 1.38), (.3, 1.62), (.12, 1.75), (.16, 1.88), (.02, 2.0)], L, S_METAL, 'g_lantern', 18, rows=9)
    s.lathe([(.02, -1.45), (.55, -1.25), (.98, -1.08), (1.0, -.92), (.7, -.82)], L, S_METAL, 'g_lantern', 18, rows=6)
    s.keep = True
    s.lathe([(.7, -.84), (.86, -.5), (.92, .05), (.86, .6), (.72, .95)], L, Mat(3, GLASS, 1, .30), 'g_lantern', 16, rows=5)
    s.lathe([(.01, -.72), (.34, -.55), (.4, -.3), (.28, 0), (.13, .35), (.01, .74)], L, SPARK, 'g_lantern', 10, rows=7)
    s.keep = False
    for i in range(6 if s.fine() else 0):
        a = TAU * i / 6
        d = V(math.sin(a), 0, math.cos(a))
        s.tube([L + d * r + V(0, h, 0) for r, h in ((.86, -.88), (1.0, -.4), (1.0, .5), (.88, .97))], [.055] * 4, S_METAL, 'g_lantern', 4, 5)
    s.part = 2
    for p, r in (((-4.2, -4.6, 3.2), .13), ((-3.9, -8.3, 2.6), .10), ((-1.3, -8.6, 3.6), .11), ((2.9, -7.6, .6), .10), ((3.6, -1.2, 1.6), .09)):
        s.ball(p, r, LIGHT, 'g_motes', 6)
    s.part = 0
    s.xf = None


# ================================================================ cape

CAPE = [Bone('seg0', None, (0, 0, -3)), Bone('seg1', 'seg0', (0, -4, -3)), Bone('seg2', 'seg1', (0, -8, -3)), Bone('seg3', 'seg2', (0, -12, -3))]
CAPE_CHAIN = [('seg0', .10), ('seg1', .36), ('seg2', .62), ('seg3', .88)]


def cape_shape(u, v):
    """The cloth, u from the player's left to right. Pleats open towards the hem."""
    a = (u - .5) * 2
    wide = 4.7 + .9 * v ** 1.2
    fold = (.10 + .52 * v) * np.cos(a * math.pi * 2.5) * (1 - .25 * a ** 2)
    wrap = .75 * np.abs(a) ** 3 * (1 - .5 * v)
    return np.stack([-a * wide, .15 - 16 * v - .25 * v * np.cos(a * math.pi * 2.5), -3.05 - .30 * np.sin(v * math.pi) - fold * .75 + wrap], -1)


@piece('cape', 'body', CAPE)
def cape(s):
    s.uv = []                          # texture position per vertex; see Piece.bake
    for sgn, u0 in ((1, 1), (-1, 12)):
        n = len(s.patches)
        s.surf(lambda u, v, sgn=sgn: cape_shape(u, v) - V(0, 0, sgn * .11), 20, 14, P_CLOTH, CAPE_CHAIN, flip=False if sgn > 0 else True, least=(8, 5))
        p = s.patches[n]
        nu, nv = s.n(20, 8), s.n(14, 5)
        U, W = np.meshgrid(np.linspace(0, 1, nu + 1), np.linspace(0, 1, nv + 1))
        U = U if sgn > 0 else 1 - U    # the inside shows the artwork's own back half
        p.uv = np.stack([(u0 + 10 * U.reshape(-1)) / 64, (1 + 16 * W.reshape(-1)) / 32], -1)
