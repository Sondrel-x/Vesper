"""Vesper Cosmetic Model (VCM) toolkit: parse authored models and pixel textures, bake runtime files.

Authoring units are Minecraft model pixels in the space of the vanilla part the model is attached
to (the same space Blockbench's "Modded Entity" format uses): -Y is up, -Z is the player's front,
-X is the player's right. See art/cosmetics/README.md for the format reference.
"""
import colorsys
import json
import math
import struct
from pathlib import Path

HERE = Path(__file__).resolve().parent
ATTACH = ['head', 'body', 'rightArm', 'leftArm', 'rightLeg', 'leftLeg']
CHANNELS = ['primary', 'secondary', 'accent', 'glow']
# Palette letters: five shades per channel, darkest first.
RAMPS = {'primary': '12345', 'secondary': 'abcde', 'accent': 'ABCDE', 'glow': 'vwxyz'}
FIXED = {'k': (22, 17, 29, 255), 'W': (255, 255, 255, 255), 'K': (8, 6, 12, 255)}
# Shade curve shared with the Java runtime (vesper.cosmetics.Palette). Index 3 is the chosen colour.
LIGHT = [0.30, 0.52, 0.76, 1.0, 1.24]
HUE_SHIFT = [-0.045, -0.028, -0.012, 0.0, 0.018]
SAT = [1.12, 1.08, 1.03, 1.0, 0.78]


def ramp(rgb):
    """Five pixel-art shades from one colour: shadows drift cool, highlights warm and desaturate."""
    r, g, b = (c / 255 for c in rgb)
    h, l, s = colorsys.rgb_to_hls(r, g, b)
    out = []
    for i in range(5):
        hh = (h + HUE_SHIFT[i]) % 1
        ll = min(0.97, max(0.04, l * LIGHT[i] if i < 4 else l + (1 - l) * (LIGHT[i] - 1) * 1.6))
        ss = min(1, s * SAT[i])
        rr, gg, bb = colorsys.hls_to_rgb(hh, ll, ss)
        out.append(tuple(round(c * 255) for c in (rr, gg, bb)))
    return out


def hexrgb(text):
    text = text.lstrip('#')
    return tuple(int(text[i:i + 2], 16) for i in (0, 2, 4))


class Texture:
    """An indexed pixel texture authored as text. Each cell is a palette letter."""

    def __init__(self, name):
        path = HERE / 'textures' / f'{name}.txt'
        self.name = name
        lines = path.read_text().splitlines()
        self.alpha = {}
        rows = []
        for line in lines:
            if line.startswith('#') or not line.strip():
                if line.startswith('#alpha '):  # "#alpha 1 0.6": palette letter, opacity
                    _, letter, value = line.split()
                    self.alpha[letter] = float(value)
                continue
            rows.append(line.rstrip('\n'))
        self.h = len(rows)
        self.w = max(len(r) for r in rows)
        self.rows = [r.ljust(self.w, '.') for r in rows]
        for y, row in enumerate(self.rows):
            for x, ch in enumerate(row):
                if ch != '.' and ch not in FIXED and not any(ch in v for v in RAMPS.values()):
                    raise ValueError(f'{path}:{y + 1}: unknown palette letter {ch!r}')

    def used_channels(self):
        used = set()
        for row in self.rows:
            for ch in row:
                for c, letters in RAMPS.items():
                    if ch in letters:
                        used.add(c)
        return [c for c in CHANNELS if c in used]

    def palette(self):
        """Ordered palette entries: (kind, data). Index 0 is transparent."""
        entries = []
        seen = {}
        for row in self.rows:
            for ch in row:
                if ch == '.' or ch in seen:
                    continue
                seen[ch] = len(entries) + 1
                entries.append(ch)
        return entries, seen

    def image(self, colors, emissive_only=False):
        from PIL import Image
        ramps = {c: ramp(hexrgb(colors[c])) for c in CHANNELS if c in colors}
        im = Image.new('RGBA', (self.w, self.h))
        px = im.load()
        for y, row in enumerate(self.rows):
            for x, ch in enumerate(row):
                if ch == '.':
                    continue
                rgba = resolve(ch, ramps, self.alpha)
                if emissive_only and ch not in RAMPS['glow']:
                    continue
                px[x, y] = rgba
        return im


def resolve(ch, ramps, alpha):
    a = round(255 * alpha.get(ch, 1.0))
    if ch in FIXED:
        r, g, b, _ = FIXED[ch]
        return (r, g, b, a)
    for c, letters in RAMPS.items():
        if ch in letters:
            r, g, b = ramps[c][letters.index(ch)]
            return (r, g, b, a)
    raise KeyError(ch)


# ---------------------------------------------------------------- geometry

def rot_matrix(rx, ry, rz):
    """Rotation in degrees applied Z, then Y, then X (Minecraft ModelPart order)."""
    rx, ry, rz = (math.radians(v) for v in (rx, ry, rz))
    cx, sx, cy, sy, cz, sz = math.cos(rx), math.sin(rx), math.cos(ry), math.sin(ry), math.cos(rz), math.sin(rz)
    X = [[1, 0, 0], [0, cx, -sx], [0, sx, cx]]
    Y = [[cy, 0, sy], [0, 1, 0], [-sy, 0, cy]]
    Z = [[cz, -sz, 0], [sz, cz, 0], [0, 0, 1]]
    return matmul(matmul(Z, Y), X)


def matmul(a, b):
    return [[sum(a[i][k] * b[k][j] for k in range(3)) for j in range(3)] for i in range(3)]


def apply(m, v):
    return [sum(m[i][k] * v[k] for k in range(3)) for i in range(3)]


def cube_quads(c, tw, th):
    """Minecraft box UV, identical to ModelPart.Cuboid, with optional inflate and mirror."""
    x0, y0, z0 = c['from']
    w, h, d = c['size']
    g = c.get('inflate', 0)
    x1, y1, z1 = x0 + w + g, y0 + h + g, z0 + d + g
    x0, y0, z0 = x0 - g, y0 - g, z0 - g
    if c.get('mirror'):
        x0, x1 = x1, x0
    u, v = c['uv']
    v1 = (x0, y0, z0); v2 = (x1, y0, z0); v3 = (x1, y1, z0); v4 = (x0, y1, z0)
    v5 = (x0, y0, z1); v6 = (x1, y0, z1); v7 = (x1, y1, z1); v8 = (x0, y1, z1)
    l, m, n, o = u, u + d, u + d + w, u + d + w + w
    p, q = u + d + w + d, u + d + w + d + w
    r, s, t = v, v + d, v + d + h
    faces = [
        ('down', [v6, v5, v1, v2], m, r, n, s),
        ('up', [v3, v4, v8, v7], n, s, o, r),
        ('west', [v1, v5, v8, v4], l, s, m, t),
        ('north', [v2, v1, v4, v3], m, s, n, t),
        ('east', [v6, v2, v3, v7], n, s, p, t),
        ('south', [v5, v6, v7, v8], p, s, q, t),
    ]
    skip = set(c.get('hide', []))
    out = []
    over = c.get('faceUV', {})
    for name, verts, ua, va, ub, vb in faces:
        if name in skip:
            continue
        if name in over:
            ou, ov = over[name]
            du, dv = ou - min(ua, ub), ov - min(va, vb)
            ua, ub, va, vb = ua + du, ub + du, va + dv, vb + dv
        uvs = [(ub, va), (ua, va), (ua, vb), (ub, vb)]
        if c.get('mirror'):
            uvs = [(ua, va), (ub, va), (ub, vb), (ua, vb)]
            verts = list(reversed(verts)); uvs = list(reversed(uvs))
        out.append([(list(p), (uu / tw, vv / th)) for p, (uu, vv) in zip(verts, uvs)])
    return out


def plane_quads(p, tw, th):
    """A single double-sided textured quad. 'axis' names the plane normal."""
    x, y, z = p['from']
    a, b = p['size']
    u, v = p['uv'][:2]
    uw, vh = (p['uv'][2], p['uv'][3]) if len(p['uv']) == 4 else (a, b)
    axis = p.get('axis', 'z')
    if axis == 'z':
        pts = [(x, y, z), (x + a, y, z), (x + a, y + b, z), (x, y + b, z)]
    elif axis == 'x':
        pts = [(x, y, z), (x, y, z + a), (x, y + b, z + a), (x, y + b, z)]
    else:  # 'y': horizontal, width along X and depth along Z
        pts = [(x, y, z), (x + a, y, z), (x + a, y, z + b), (x, y, z + b)]
    uvs = [(u, v), (u + uw, v), (u + uw, v + vh), (u, v + vh)]
    if p.get('flipU'):
        uvs = [(u + uw, v), (u, v), (u, v + vh), (u + uw, v + vh)]
    return [[(list(pt), (uu / tw, vv / th)) for pt, (uu, vv) in zip(pts, uvs)]]


def normal(quad):
    a, b, c = (q[0] for q in quad[:3])
    e1 = [b[i] - a[i] for i in range(3)]
    e2 = [c[i] - a[i] for i in range(3)]
    n = [e1[1] * e2[2] - e1[2] * e2[1], e1[2] * e2[0] - e1[0] * e2[2], e1[0] * e2[1] - e1[1] * e2[0]]
    ln = math.sqrt(sum(v * v for v in n)) or 1
    return [v / ln for v in n]


class Model:
    def __init__(self, name):
        self.name = name
        data = json.loads((HERE / 'models' / f'{name}.json').read_text())
        self.data = data
        self.attach = data.get('attach', 'body')
        self.tw, self.th = data['size']
        self.render = data.get('render', 'cutout')
        self.texture = data.get('texture')
        bones = [dict(b) for b in data['bones']]
        for left, right in data.get('mirror', []):
            bones += mirrored(bones, left, right)
        self.bones = bones
        self.index = {b['name']: i for i, b in enumerate(bones)}
        for b in bones:
            if b.get('parent') and b['parent'] not in self.index:
                raise ValueError(f'{name}: bone {b["name"]} has unknown parent {b["parent"]}')

    def quads(self):
        """Yield (bone_index, quad) with positions relative to the bone pivot, in pixels."""
        out = []
        for i, b in enumerate(self.bones):
            px, py, pz = b.get('pivot', [0, 0, 0])
            geo = []
            for c in b.get('cubes', []):
                geo += cube_quads(c, self.tw, self.th)
            for p in b.get('planes', []):
                geo += plane_quads(p, self.tw, self.th)
            for q in geo:
                out.append((i, [([pt[0] - px, pt[1] - py, pt[2] - pz], uv) for pt, uv in q]))
        return out

    def world(self, pose=None):
        """Quads in attach-part space for previews. pose: bone name -> extra rotation degrees."""
        pose = pose or {}
        mats = {}

        def transform(i):
            if i in mats:
                return mats[i]
            b = self.bones[i]
            rx, ry, rz = b.get('rot', [0, 0, 0])
            ex = pose.get(b['name'], (0, 0, 0))
            r = rot_matrix(rx + ex[0], ry + ex[1], rz + ex[2])
            pivot = b.get('pivot', [0, 0, 0])
            if b.get('parent'):
                pm, pt = transform(self.index[b['parent']])
                pp = self.bones[self.index[b['parent']]].get('pivot', [0, 0, 0])
                local = [pivot[k] - pp[k] for k in range(3)]
                t = [pt[k] + apply(pm, local)[k] for k in range(3)]
                m = matmul(pm, r)
            else:
                t, m = list(pivot), r
            mats[i] = (m, t)
            return mats[i]

        out = []
        for i, q in self.quads():
            m, t = transform(i)
            out.append([([t[k] + apply(m, pt)[k] for k in range(3)], uv) for pt, uv in q])
        return out


def mirrored(bones, left, right):
    """Copy the subtree rooted at bone 'left' across the X axis, renaming left->right."""
    names = {left}
    for b in bones:
        if b.get('parent') in names:
            names.add(b['name'])
    out = []
    for b in bones:
        if b['name'] not in names:
            continue
        m = json.loads(json.dumps(b))
        m['name'] = b['name'].replace(left, right) if b['name'] != left else right
        if m.get('parent') in names:
            m['parent'] = m['parent'].replace(left, right) if m['parent'] != left else right
        px, py, pz = m.get('pivot', [0, 0, 0])
        m['pivot'] = [-px, py, pz]
        rx, ry, rz = m.get('rot', [0, 0, 0])
        m['rot'] = [rx, -ry, -rz]
        for c in m.get('cubes', []):
            x, y, z = c['from']
            c['from'] = [-x - c['size'][0], y, z]
            c['mirror'] = not c.get('mirror', False)
        for p in m.get('planes', []):
            x, y, z = p['from']
            if p.get('axis', 'z') in ('z', 'y'):
                p['from'] = [-x - p['size'][0], y, z]
                p['flipU'] = not p.get('flipU', False)
            else:
                p['from'] = [-x, y, z]
        m['mirrorOf'] = b['name']
        out.append(m)
    return out


# ---------------------------------------------------------------- runtime binary

MAGIC = 0x56434D31  # "VCM1"


def bake_model(model, texture, path, detail=()):
    """Write a VCM1 file. Positions are stored in blocks (pixels / 16), relative to the bone pivot."""
    quads = model.quads()
    flags = (1 if model.render == 'translucent' else 0)
    with open(path, 'wb') as f:
        w = lambda fmt, *v: f.write(struct.pack('>' + fmt, *v))
        w('i', MAGIC)
        letters, index = texture.palette()
        if any(ch in RAMPS['glow'] for ch in letters):
            flags |= 2
        w('B', flags)
        w('HH', texture.w, texture.h)
        w('B', len(letters))
        for ch in letters:
            a = round(255 * texture.alpha.get(ch, 1.0))
            if ch in FIXED:
                r, g, b, _ = FIXED[ch]
                w('BI', 0, (a << 24) | (r << 16) | (g << 8) | b)
            else:
                for ci, c in enumerate(CHANNELS):
                    if ch in RAMPS[c]:
                        w('BBBB', 1, ci, RAMPS[c].index(ch), a)
        data = bytearray(texture.w * texture.h)
        for y, row in enumerate(texture.rows):
            for x, ch in enumerate(row):
                data[y * texture.w + x] = 0 if ch == '.' else index[ch]
        f.write(bytes(data))
        w('B', len(model.bones))
        for b in model.bones:
            name = b['name'].encode()
            w('H', len(name)); f.write(name)
            w('b', model.index[b['parent']] if b.get('parent') else -1)
            px, py, pz = b.get('pivot', [0, 0, 0])
            if b.get('parent'):
                pp = model.bones[model.index[b['parent']]].get('pivot', [0, 0, 0])
                px, py, pz = px - pp[0], py - pp[1], pz - pp[2]
            w('fff', px / 16, py / 16, pz / 16)
            w('fff', *(math.radians(v) for v in b.get('rot', [0, 0, 0])))
            w('B', (1 if (b['name'] in detail or b.get('mirrorOf') in detail) else 0))
        w('B', ATTACH.index(model.attach))
        w('H', len(quads))
        for bone, q in quads:
            n = normal(q)
            w('B', bone)
            w('fff', *n)
            for pt, (u, v) in q:
                w('fffff', pt[0] / 16, pt[1] / 16, pt[2] / 16, u, v)
    return len(quads)
