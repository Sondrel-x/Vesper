"""Smooth cosmetic models: curved surfaces built from formulas, at three levels of detail.

A piece is a function build(s) that adds surfaces to a Sculpt. Calling it with a lower s.q gives the same
shape with fewer faces, so the distance levels never need hand work. Author space per attached part, in
Minecraft pixels: +x is the player's left, +y is up, +z is the player's front, origin at the part's pivot.
The head is x -4..4, y 0..8, z -4..4 and the body x -4..4, y -12..0, z -2..2. bake() converts to the
game's space (y and z flip, which keeps the winding).

Colour comes from a small shade map per material: across is how much the surface faces the viewer, down is
how much it faces up. The same formulas are in ShadeMap.java, so thumbnails match the game.
"""
import math
import struct
import numpy as np

MAGIC = 0x56434D32                     # "VCM2"
TILE = 32                              # one material's shade map is TILE x TILE texels
LODS = (.86, .47, .22)
BUDGET = (1700, 560, 190)              # faces per piece at each level
CLOTH, MATTE, SATIN, METAL, PEARL, GLOW, GLASS, INK = 0, 1, 2, 3, 4, 5, 6, 7
WHITE = 4                               # channel with a fixed white, for eye highlights
CHANNELS = ['primary', 'secondary', 'accent', 'glow']
BASE, CLEAR, LIT = 0, 1, 2             # draw pass


class Mat:
    """channel 0-3, finish, brightness of the base colour, opacity."""

    def __init__(self, channel, finish=CLOTH, tone=1.0, alpha=1.0):
        self.channel, self.finish, self.tone, self.alpha = channel, finish, tone, alpha

    @property
    def key(self):
        return self.channel, self.finish, round(self.tone * 100), round(self.alpha * 255)

    @property
    def layer(self):
        return LIT if self.finish == GLOW else CLEAR if self.alpha < 1 else BASE


# ------------------------------------------------------------------ colour

def shade(rgb, finish, tone=1.0, glow=2):
    """TILE x TILE x 3 floats 0..1. Keep in step with ShadeMap.java."""
    f = ((np.arange(TILE) + .5) / TILE)[None, :, None]
    h = ((np.arange(TILE) + .5) / TILE)[:, None, None]
    c = np.minimum(1, np.array(rgb, float)[None, None] / 255 * tone)
    lum = float(c[0, 0] @ (.3, .59, .11))
    e = 1 - f
    if finish == INK:
        return np.clip(np.array([.045, .035, .06]) + .10 * e ** 3 * np.ones_like(h), 0, 1)
    if finish == GLOW:
        k = (.55, .82, 1.0, 1.15)[glow]
        w = (.0, .12, .28, .55)[glow] * f ** 2
        return np.clip(np.broadcast_to((c * (1 - w) + w) * k * (.86 + .14 * h), (TILE, TILE, 3)), 0, 1)
    base = c * (.70 + .34 * h)
    if finish == MATTE:
        out = base
    elif finish == CLOTH:
        out = base * (.94 + .06 * f) + (.16 + .3 * c) * e ** 3 * .55
    elif finish == SATIN:
        spec = np.exp(-((f - .80) ** 2 / .030 + (h - .84) ** 2 / .022))
        out = base * (.90 + .1 * f) + .34 * spec + (.12 + .35 * c) * e ** 4 * .7
    elif finish == METAL:
        r = h * 2 - 1
        band = .5 + .5 * np.sin(r * 4.2 + f * 2.2 - .4)
        spec = np.exp(-((f - .74) ** 2 / .016 + (h - .80) ** 2 / .012))
        out = c * (.42 + .72 * band * (.55 + .45 * h)) + (.35 + .5 * c) * spec * .8 + c * e ** 3 * .45
    elif finish == PEARL:
        p = math.tau * (f * .9 + h * .35)
        tint = np.concatenate([np.cos(p), np.cos(p - 2.1), np.cos(p - 4.2)], 2)
        out = base + .10 * tint * (.4 + .6 * lum) + (.18 + .3 * c) * e ** 2 * .6
        out = out + .28 * np.exp(-((f - .82) ** 2 / .05 + (h - .82) ** 2 / .04))
    else:                              # GLASS
        spec = np.exp(-((f - .72) ** 2 / .010 + (h - .82) ** 2 / .010))
        out = c * (.62 + .30 * h) + .55 * spec + (.25 + .55 * c) * e ** 2 * .8
    return np.clip(np.broadcast_to(out, (TILE, TILE, 3)), 0, 1)


def rgb(text):
    text = text.lstrip('#')
    return tuple(int(text[i:i + 2], 16) for i in (0, 2, 4))


# ------------------------------------------------------------------ helpers

def V(*v):
    return np.array(v, float)


def norm(v):
    return v / np.maximum(np.linalg.norm(v, axis=-1, keepdims=True), 1e-9)


def curve(keys, t):
    """Catmull-Rom through evenly spaced keys. t may be an array."""
    k = np.asarray(keys, float)
    k = k[:, None] if k.ndim == 1 else k
    n = len(k) - 1
    x = np.clip(np.asarray(t, float), 0, 1) * n
    i = np.minimum(x.astype(int), n - 1)
    f = (x - i)[..., None]
    p = [k[np.clip(i + d, 0, n)] for d in (-1, 0, 1, 2)]
    out = .5 * (2 * p[1] + (p[2] - p[0]) * f + (2 * p[0] - 5 * p[1] + 4 * p[2] - p[3]) * f ** 2
                + (3 * p[1] - p[0] - 3 * p[2] + p[3]) * f ** 3)
    return out[..., 0] if np.ndim(keys[0]) == 0 else out


def rot(rx=0, ry=0, rz=0):
    x, y, z = (math.radians(a) for a in (rx, ry, rz))
    X = np.array([[1, 0, 0], [0, math.cos(x), -math.sin(x)], [0, math.sin(x), math.cos(x)]])
    Y = np.array([[math.cos(y), 0, math.sin(y)], [0, 1, 0], [-math.sin(y), 0, math.cos(y)]])
    Z = np.array([[math.cos(z), -math.sin(z), 0], [math.sin(z), math.cos(z), 0], [0, 0, 1]])
    return Z @ Y @ X


def smooth01(x, a, b):
    t = np.clip((x - a) / (b - a), 0, 1)
    return t * t * (3 - 2 * t)


class Patch:
    def __init__(self, P, N, quads, mat, bones, shade_, part, flat):
        self.P, self.N, self.quads, self.mat, self.bones = P, N, quads, mat, bones
        self.shade, self.part, self.flat = shade_, part, flat
        self.keep = False


class Sculpt:
    """Collects surfaces. bone: a name, or a chain [(name, t0), (name, t1), ...] blended along v."""

    def __init__(self, q=1.0):
        self.q = q
        self.patches = []
        self.part = 0
        self.keep = False              # True: never dropped at the far levels
        self.xf = None                 # optional (matrix, offset) applied to everything added

    def n(self, full, least=3):
        return max(least, int(round(full * self.q)))

    def fine(self, limit=.4):
        """False at the far level: skip small parts there."""
        return self.q >= limit

    # -- general surface: fn(u, v) with arrays 0..1 -> (..., 3)
    def surf(self, fn, nu, nv, mat, bone='root', wrap=False, flip=False, least=(3, 1), shade_=None, flat=False,
             weights=None, paint=None):
        """paint(u, v, points) -> index per face picks from a list of materials."""
        nu, nv = self.n(nu, least[0]), self.n(nv, least[1])
        u = np.linspace(0, 1, nu + 1)
        v = np.linspace(0, 1, nv + 1)
        U, W = np.meshgrid(u, v)
        P = np.asarray(fn(U, W), float)
        if wrap:
            P[:, -1] = P[:, 0]
        idx = np.arange((nu + 1) * (nv + 1)).reshape(nv + 1, nu + 1)
        quads = np.stack([idx[:-1, :-1], idx[:-1, 1:], idx[1:, 1:], idx[1:, :-1]], -1).reshape(-1, 4)
        if flip:
            quads = quads[:, ::-1]
        pts = P.reshape(-1, 3)
        # Normals come from the faces, with the seam and the poles welded.
        key = np.round(pts, 4)
        _, weld = np.unique(key, axis=0, return_inverse=True)
        weld = weld.reshape(-1)
        fnorm = np.cross(pts[quads[:, 2]] - pts[quads[:, 0]], pts[quads[:, 3]] - pts[quads[:, 1]])
        acc = np.zeros((weld.max() + 1, 3))
        for k in range(4):
            np.add.at(acc, weld[quads[:, k]], fnorm)
        N = norm(acc)[weld]
        keep = np.linalg.norm(fnorm, axis=1) > 1e-7
        quads = quads[keep]
        T = W.reshape(-1)
        skin = self._skin(bone, T, len(pts)) if weights is None else weights(U.reshape(-1), T)
        sh = None if shade_ is None else np.broadcast_to(shade_(U, W), U.shape).reshape(-1).astype(float)
        if paint is None:
            self._add(pts, N, quads, mat, skin, sh, flat)
            return self
        pick = np.asarray(paint(U.reshape(-1)[quads].mean(1), T[quads].mean(1), pts[quads].mean(1)))
        for k, m in enumerate(mat):
            sel = quads[pick == k]
            if len(sel):
                used, inv = np.unique(sel, return_inverse=True)
                self._add(pts[used], N[used], inv.reshape(-1, 4), m, [skin[i] for i in used],
                          None if sh is None else sh[used], flat)
        return self

    def _skin(self, bone, t, n):
        if isinstance(bone, str):
            return [(bone, bone, 1.0)] * n
        out = []
        for x in t:
            k = 0
            while k < len(bone) - 1 and x > bone[k + 1][1]:
                k += 1
            if k >= len(bone) - 1:
                out.append((bone[-1][0], bone[-1][0], 1.0))
            else:
                a, b = bone[k], bone[k + 1]
                out.append((a[0], b[0], float(1 - smooth01(x, a[1], b[1]))))
        return out

    def _add(self, P, N, quads, mat, bones, sh, flat=False):
        if self.xf is not None:
            m, o = self.xf
            P, N = P @ m.T + o, N @ np.linalg.inv(m)
            N = norm(N)
            if np.linalg.det(m) < 0:
                quads = quads[:, ::-1]
        if flat:                       # crystals and blades: hard edges
            P = P[quads].reshape(-1, 3)
            bones = [bones[i] for i in quads.reshape(-1)]
            sh = None if sh is None else sh[quads].reshape(-1)
            quads = np.arange(len(P)).reshape(-1, 4)
            f = np.cross(P[quads[:, 2]] - P[quads[:, 0]], P[quads[:, 3]] - P[quads[:, 1]])
            N = np.repeat(norm(f), 4, 0)
        self.patches.append(Patch(P, N, quads, mat, bones, np.ones(len(P)) if sh is None else sh, self.part, flat))
        self.patches[-1].keep = self.keep

    # -- shapes
    def ball(self, at, r, mat, bone='root', seg=16, rings=None, turn=None, power=2.0, flat=False, least=(5, 3), shade_=None, paint=None):
        """Ellipsoid. power above 2 gives a rounded box, towards 1 a diamond."""
        r = np.broadcast_to(np.asarray(r, float), 3)
        m = np.eye(3) if turn is None else rot(*turn)
        at = np.asarray(at, float)

        def pw(x):
            return np.sign(x) * np.abs(x) ** (2 / power)

        def fn(u, v):
            a, b = u * math.tau, (v - .5) * math.pi
            p = np.stack([pw(np.cos(b)) * pw(np.sin(a)), pw(np.sin(b)), pw(np.cos(b)) * pw(np.cos(a))], -1) * r
            return p @ m.T + at
        return self.surf(fn, seg, rings or seg // 2, mat, bone, True, least=least, flat=flat, shade_=shade_, paint=paint)

    def tube(self, path, radius, mat, bone='root', seg=10, rows=12, up=(0, 0, 1), closed=False, section=None,
             cap=True, least=(4, 2), shade_=None, flat=False, twist=0, paint=None):
        """Sweep a round section along a curve. radius: keys of r or (across, along up)."""
        up = np.asarray(up, float)
        path = [np.asarray(p, float) for p in path]
        if closed:
            path = path + [path[0]]
        nv = self.n(rows, least[1])
        t = np.linspace(0, 1, nv + 1)
        if closed:
            k = np.array([path[-2]] + path + [path[1]])
            m = len(path) - 1
            x = t * m + 1
            i = np.minimum(x.astype(int), m)
            f = (x - i)[:, None]
            a, b, c, d = k[i - 1], k[i], k[i + 1], k[np.minimum(i + 2, len(k) - 1)]
            C = .5 * (2 * b + (c - a) * f + (2 * a - 5 * b + 4 * c - d) * f ** 2 + (3 * b - a - 3 * c + d) * f ** 3)
            C[-1] = C[0]
            D = np.roll(C[:-1], -1, 0) - np.roll(C[:-1], 1, 0)
            D = np.vstack([D, D[:1]])
        else:
            C = curve(path, t)
            D = np.gradient(C, axis=0)
        D = norm(D)
        rk = np.array([np.broadcast_to(np.asarray(k, float), 2) for k in radius])
        rk = np.vstack([rk, rk]) if len(rk) == 1 else rk
        R = np.maximum(curve(rk, t), 0)
        X = np.cross(up, D)
        for j in range(len(X)):        # keep the frame steady where the path runs along "up"
            if np.linalg.norm(X[j]) < .12:
                X[j] = X[j - 1] if j else np.cross(up + V(.31, .17, .23), D[j])
        X = norm(X)
        Y = np.cross(D, X)
        caps = cap and not closed

        def fn(u, v):
            a = u * math.tau
            nvv = v.shape[0]
            j = np.minimum(np.arange(nvv), nv)
            s = np.ones_like(a) if section is None else section(a, v)
            a = a + twist * v
            return (C[j][:, None] + X[j][:, None] * (np.cos(a) * R[j, 0][:, None] * s)[..., None]
                    + Y[j][:, None] * (np.sin(a) * R[j, 1][:, None] * s)[..., None])
        self.surf(fn, seg, rows, mat, bone, True, least=least, shade_=shade_, flat=flat, paint=paint)
        if caps:                       # close the ends with a small dome unless they already end in a point
            for j, sgn in ((0, -1), (nv, 1)):
                if R[j].max() < .06:
                    continue
                c, d, x, y, r = C[j], D[j] * sgn, X[j], Y[j], R[j]
                name = bone if isinstance(bone, str) else bone[0 if j == 0 else -1][0]

                def dome(u, v, c=c, d=d, x=x, y=y, r=r):
                    a, b = u * math.tau, v * math.pi / 2
                    s = np.ones_like(a) if section is None else section(a, np.full_like(a, float(j > 0)))
                    a = a + twist * (j > 0)
                    return (c + x * (np.cos(a) * np.cos(b) * r[0] * s)[..., None] + y * (np.sin(a) * np.cos(b) * r[1] * s)[..., None]
                            + d * (np.sin(b) * min(r) * .55)[..., None])
                self.surf(dome, seg, 2, mat if paint is None else mat[int(np.asarray(paint(np.zeros(1), np.array([float(j > 0)]), c[None]))[0])], name, True, flip=sgn < 0, least=(least[0], 1), flat=flat)
        return self

    def lathe(self, profile, at, mat, bone='root', seg=16, turn=None, rows=None, hard=False, least=(6, 1), section=None, squash=(1, 1)):
        """Spin (radius, height) points around an axis. hard keeps each edge sharp."""
        m = np.eye(3) if turn is None else rot(*turn)
        at = np.asarray(at, float)
        spans = [profile[i:i + 2] for i in range(len(profile) - 1)] if hard else [profile]
        for pts in spans:
            pts = np.asarray(pts, float)

            def fn(u, v, pts=pts):
                a = u * math.tau
                if hard:
                    p = pts[0] + (pts[1] - pts[0]) * v[..., None]
                else:
                    p = curve(pts, v)
                r = np.maximum(p[..., 0], 0) * (1 if section is None else section(a, v))
                return np.stack([r * np.sin(a) * squash[0], p[..., 1], r * np.cos(a) * squash[1]], -1) @ m.T + at
            self.surf(fn, seg, 1 if hard else (rows or len(profile) * 2), mat, bone, True, least=least)
        return self

    def ring(self, at, r, thick, mat, bone='root', seg=32, side=6, turn=None, arc=(0, 360), wave=None, taper=False):
        """Torus or arc around +y, before turn. thick: r or (outward, up)."""
        m = np.eye(3) if turn is None else rot(*turn)
        at = np.asarray(at, float)
        th = np.broadcast_to(np.asarray(thick, float), 2)
        rr = np.broadcast_to(np.asarray(r, float), 2)
        full = arc[1] - arc[0] >= 360

        def fn(u, v):
            a = np.radians(arc[0] + (arc[1] - arc[0]) * v)
            b = -u * math.tau
            k = np.sin(np.clip(v, 0, 1) * math.pi) ** .5 if taper else 1
            w = 0 if wave is None else wave(a)
            o = np.cos(b) * th[0] * k
            return np.stack([(rr[0] + o) * np.sin(a), np.sin(b) * th[1] * k + w, (rr[1] + o) * np.cos(a)], -1) @ m.T + at
        return self.surf(fn, side, seg, mat, bone, True, least=(4, 8 if full else 3))

    def gem(self, at, r, h, mat, bone='root', sides=6, turn=None, low=None):
        """Faceted crystal."""
        m = np.eye(3) if turn is None else rot(*turn)
        at = np.asarray(at, float)
        low = h if low is None else low
        prof = np.array([(0, -low), (r, -low * .28), (r, h * .34), (0, h)], float)
        self.lathe_flat(prof, at, mat, bone, sides, m)
        return self

    def lathe_flat(self, prof, at, mat, bone, sides, m=np.eye(3), squash=1.0):
        q = self.q
        self.q = 1

        def fn(u, v):
            a = u * math.tau
            p = prof[np.round(v * (len(prof) - 1)).astype(int)]
            return np.stack([p[..., 0] * np.sin(a), p[..., 1], p[..., 0] * np.cos(a) * squash], -1) @ m.T + at
        self.surf(fn, sides, len(prof) - 1, mat, bone, True, flat=True)
        self.q = q

    # -- both sides of the body
    def mirrored(self, start, rename):
        """Copy every patch added since index start across x. rename maps bone names."""
        for p in list(self.patches[start:]):
            P, N = p.P * V(-1, 1, 1), p.N * V(-1, 1, 1)
            bones = [(rename.get(a, a), rename.get(b, b), w) for a, b, w in p.bones]
            self.patches.append(Patch(P, N, p.quads[:, ::-1], p.mat, bones, p.shade.copy(), p.part, p.flat))
        return self

    def faces(self):
        return sum(len(p.quads) for p in self.patches)


# ------------------------------------------------------------------ occlusion

def occlusion(patches, reach=2.2):
    """Darken vertices that sit in creases or under other parts, from the solid surfaces around them."""
    solid = [p for p in patches if p.mat.finish not in (GLOW, GLASS)]
    if not solid:
        return
    C, A, Nn = [], [], []
    for p in solid:
        q = p.P[p.quads]
        n = np.cross(q[:, 2] - q[:, 0], q[:, 3] - q[:, 1]) / 2
        C.append(q.mean(1)); A.append(np.linalg.norm(n, axis=1)); Nn.append(norm(n))
    C, A, Nn = np.vstack(C), np.concatenate(A), np.vstack(Nn)
    for p in solid:
        out = np.zeros(len(p.P))
        for s in range(0, len(p.P), 512):
            d = C[None] - (p.P[s:s + 512, None] + p.N[s:s + 512, None] * .04)
            r2 = (d ** 2).sum(-1)
            r = np.sqrt(r2) + 1e-6
            front = np.maximum(0, (d * p.N[s:s + 512, None]).sum(-1) / r - .08)
            face = np.abs((d * Nn[None]).sum(-1)) / r
            out[s:s + 512] = (A[None] * front * face / (math.pi * r2 + A[None]) * np.exp(-(r / reach) ** 2)).sum(1)
        p.shade = p.shade * (1 - .62 * np.clip(out * 1.15, 0, 1))


# ------------------------------------------------------------------ pieces to file

class Bone:
    def __init__(self, name, parent=None, at=(0, 0, 0), turn=(0, 0, 0)):
        self.name, self.parent, self.at, self.turn = name, parent, at, turn


class Piece:
    def __init__(self, attach, build, bones=None, parts=(), budget=BUDGET):
        self.attach, self.build = attach, build
        self.bones = bones or [Bone('root')]
        self.parts = list(parts)
        self.budget = budget
        self._lods = {}

    def lod(self, level):
        if level not in self._lods:
            s = Sculpt(LODS[level])
            self.build(s)
            occlusion(s.patches)
            if level:                  # keep the largest surfaces, small ones are under a pixel out there
                size = lambda p: (p.keep, np.linalg.norm(np.ptp(p.P, axis=0)))
                left, kept = self.budget[level], []
                for p in sorted(s.patches, key=size, reverse=True):
                    if len(p.quads) <= left:
                        kept.append(p)
                        left -= len(p.quads)
                s.patches = [p for p in s.patches if any(p is k for k in kept)]
            s.patches.sort(key=lambda p: (p.mat.layer, p.part))
            self._lods[level] = s
        return self._lods[level]

    def materials(self):
        out = []
        for p in self.lod(0).patches:
            if p.mat.key not in out:
                out.append(p.mat.key)
        return out

    def channels(self):
        used = {k[0] for k in self.materials() if k[1] != INK and k[0] != WHITE}
        return [c for i, c in enumerate(CHANNELS) if i in used]

    def bake(self, path):
        """VCM2, big-endian. Positions are 1/2048 block, relative to the attached part."""
        from vcm import ATTACH
        mats = self.materials()
        index = {b.name: i for i, b in enumerate(self.bones)}
        assert len(mats) <= 12, (path, len(mats))
        counts = []
        with open(path, 'wb') as f:
            def w(fmt, *v):
                f.write(struct.pack('>' + fmt, *v))
            painted = hasattr(self.lod(0), 'uv')
            w('IBB', MAGIC, int(painted), len(mats))
            for c, fin, tone, alpha in mats:
                w('BBBB', c, fin, min(tone, 255), alpha)
            w('B', len(self.bones))
            for b in self.bones:
                n = b.name.encode()
                w('B', len(n)); f.write(n)
                w('b', index[b.parent] if b.parent else -1)
                w('fff', b.at[0] / 16, -b.at[1] / 16, -b.at[2] / 16)
                w('fff', *(math.radians(a) for a in b.turn))
            w('BB', ATTACH.index(self.attach), len(LODS))
            for level in range(len(LODS)):
                s = self.lod(level)
                verts, quads, runs, base = [], [], [], 0
                for p in s.patches:
                    m = mats.index(p.mat.key) if p.mat.key in mats else None
                    assert m is not None, (path, 'material only used far away')
                    P = np.round(p.P * V(1, -1, -1) / 16 * 2048).astype(int)
                    assert abs(P).max() < 32767, path
                    N = np.round(p.N * V(1, -1, -1) * 127).astype(int)
                    sh = np.clip(np.round(p.shade * 255), 0, 255).astype(int)
                    uv = np.round(p.uv * 65535).astype(int) if painted else None
                    for i in range(len(P)):
                        a, b, wt = p.bones[i]
                        verts.append((*P[i], *N[i], index[a], index[b], round(wt * 255), m, sh[i], *(uv[i] if painted else ())))
                    if not runs or runs[-1][:2] != [p.mat.layer, p.part]:
                        runs.append([p.mat.layer, p.part, 0, 0])
                    runs[-1][2] += len(P)
                    runs[-1][3] += len(p.quads)
                    quads += [[int(i) + base for i in q] for q in p.quads]
                    base += len(P)
                assert 0 < len(verts) < 65535 and len(quads) <= self.budget[level], (path, level, len(quads))
                # Each run owns a stretch of vertices and faces, so a hidden part costs nothing.
                w('HHB', len(verts), len(quads), len(runs))
                for r in runs:
                    w('BBHH', *r)
                for v in verts:
                    w('hhhbbbBBBBBHH' if painted else 'hhhbbbBBBBB', *v)
                for q in quads:
                    w('HHHH', *q)
                counts.append(len(quads))
        return counts


# ------------------------------------------------------------------ preview

def world_matrices(piece):
    """Rest pose of each bone in the game's space, as (matrix, offset) for points in bind space."""
    out = []
    names = {b.name: i for i, b in enumerate(piece.bones)}
    from vcm import rot_matrix
    for b in piece.bones:
        at = V(b.at[0], -b.at[1], -b.at[2])
        pa = V(0, 0, 0)
        if b.parent:
            p = piece.bones[names[b.parent]]
            pa = V(p.at[0], -p.at[1], -p.at[2])
        r = np.array(rot_matrix(*b.turn))
        if b.parent:
            m, o, _ = out[names[b.parent]]
            out.append((m @ r, m @ (at - pa) + o, at))
        else:
            out.append((r, at.copy(), at))
    return out


def posed(piece, level):
    """(positions, normals, patch) in the attached part's game space with the rest pose applied."""
    mats = world_matrices(piece)
    idx = {b.name: i for i, b in enumerate(piece.bones)}
    for p in piece.lod(level).patches:
        P, N = p.P * V(1, -1, -1), p.N * V(1, -1, -1)
        a = np.array([idx[x[0]] for x in p.bones]); b = np.array([idx[x[1]] for x in p.bones])
        wt = np.array([x[2] for x in p.bones])[:, None]
        M = np.array([m for m, _, _ in mats]); O = np.array([o for _, o, _ in mats]); C = np.array([c for _, _, c in mats])

        def go(i):
            return np.einsum('nij,nj->ni', M[i], P - C[i]) + O[i], np.einsum('nij,nj->ni', M[i], N)
        (pa, na), (pb, nb) = go(a), go(b)
        yield pa * wt + pb * (1 - wt), norm(na * wt + nb * (1 - wt)), p


def draw(scene, piece, colors, level=1, offset=(0, 0, 0), finish=0, glow=2, hide=0, ss=1):
    """Rasterise into a preview.Scene with the same shading the game uses."""
    from preview import PARTS
    base = V(*PARTS[piece.attach][0]) + np.asarray(offset, float)
    cy, sy, cp, sp = math.cos(scene.yaw), math.sin(scene.yaw), math.cos(scene.pitch), math.sin(scene.pitch)
    view = np.array([[1, 0, 0], [0, cp, -sp], [0, sp, cp]]) @ np.array([[cy, 0, -sy], [0, 1, 0], [sy, 0, cy]])
    todo = {0: [], 1: [], 2: []}
    for P, N, p in posed(piece, level):
        if p.part and hide >> (p.part - 1) & 1:
            continue
        todo[p.mat.layer].append((P + base, N, p))
    l1, l2 = norm(V(-.35, -.75, -.55)), norm(V(.6, -.3, -.4))
    for layer in (0, 2, 1):
        for P, N, p in todo[layer]:
            m = p.mat
            fin = finish if finish and m.finish < GLOW else m.finish
            tex = shade((244, 244, 248) if m.channel == WHITE else colors[m.channel], fin, m.tone, glow)
            X = (P - np.asarray(scene.center)) @ view.T
            nv = N @ view.T
            back = nv[:, 2] > 0
            f = np.abs(nv[:, 2])
            h = np.where(back, N[:, 1], -N[:, 1]) * .5 + .5
            nl = np.where(back[:, None], -nv, nv)
            light = np.minimum(1, .56 + .36 * np.maximum(0, nl @ l1) + .2 * np.maximum(0, nl @ l2)) * 1.08
            if layer == 2 and glow:
                light = np.ones_like(light)
            scr = np.stack([scene.size / 2 + X[:, 0] * scene.scale, scene.size / 2 + X[:, 1] * scene.scale, X[:, 2]], -1)
            att = np.stack([f, h, light * p.shade], -1)
            order = p.quads if layer != 1 else p.quads[np.argsort(-X[p.quads][:, :, 2].mean(1))]
            for q in order:
                for tri in ((0, 1, 2), (0, 2, 3)):
                    _tri(scene, scr[q[list(tri)]], att[q[list(tri)]], tex, m.alpha)


def _tri(scene, p, a, tex, alpha):
    lo = np.maximum(np.floor(p[:, :2].min(0)).astype(int), 0)
    hi = np.minimum(np.ceil(p[:, :2].max(0)).astype(int), scene.size - 1)
    if (lo > hi).any():
        return
    (x0, y0, z0), (x1, y1, z1), (x2, y2, z2) = p
    area = (x1 - x0) * (y2 - y0) - (x2 - x0) * (y1 - y0)
    if abs(area) < 1e-9:
        return
    xs = np.arange(lo[0], hi[0] + 1)[None] + .5
    ys = np.arange(lo[1], hi[1] + 1)[:, None] + .5
    w0 = ((x1 - xs) * (y2 - ys) - (x2 - xs) * (y1 - ys)) / area
    w1 = ((x2 - xs) * (y0 - ys) - (x0 - xs) * (y2 - ys)) / area
    w2 = 1 - w0 - w1
    z = w0 * z0 + w1 * z1 + w2 * z2
    D = scene.depth[lo[1]:hi[1] + 1, lo[0]:hi[0] + 1]
    keep = (w0 >= -1e-4) & (w1 >= -1e-4) & (w2 >= -1e-4) & (z < D)
    if not keep.any():
        return
    b = np.stack([w0[keep], w1[keep], w2[keep]], -1) @ a
    ti = np.clip((b[:, 1] * TILE).astype(int), 0, TILE - 1)
    tj = np.clip((b[:, 0] * TILE).astype(int), 0, TILE - 1)
    col = tex[ti, tj] * b[:, 2:3]
    dst = scene.color[lo[1]:hi[1] + 1, lo[0]:hi[0] + 1]
    if alpha < 1:
        old = dst[keep]
        dst[keep] = np.concatenate([old[:, :3] * (1 - alpha) + col * alpha, np.maximum(old[:, 3:], alpha)], 1)
    else:
        dst[keep] = np.concatenate([col, np.ones((len(col), 1))], 1)
        D[keep] = z[keep]
