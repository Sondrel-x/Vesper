"""Software preview of cosmetics on a mannequin, using the same baked geometry and UVs as the game.

Used for wardrobe thumbnails, the launcher's outfit preview strips and art review contact sheets.
"""
import math
import numpy as np
from PIL import Image, ImageDraw
from vcm import cube_quads, ATTACH

# Vanilla player part pivots (model pixels) and cuboids, wide arms.
PARTS = {
    'head': ((0, 0, 0), [dict(from_=(-4, -8, -4), size=(8, 8, 8), uv=(0, 0)),
                          dict(from_=(-4, -8, -4), size=(8, 8, 8), uv=(32, 0), inflate=.5)]),
    'body': ((0, 0, 0), [dict(from_=(-4, 0, -2), size=(8, 12, 4), uv=(16, 16))]),
    'rightArm': ((-5, 2, 0), [dict(from_=(-3, -2, -2), size=(4, 12, 4), uv=(40, 16))]),
    'leftArm': ((5, 2, 0), [dict(from_=(-1, -2, -2), size=(4, 12, 4), uv=(32, 48))]),
    'rightLeg': ((-1.9, 12, 0), [dict(from_=(-2, 0, -2), size=(4, 12, 4), uv=(0, 16))]),
    'leftLeg': ((1.9, 12, 0), [dict(from_=(-2, 0, -2), size=(4, 12, 4), uv=(16, 48))]),
}


def mannequin_skin():
    """An original neutral stand-in skin: charcoal tailoring with violet piping."""
    im = Image.new('RGBA', (64, 64), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    skin, shade = (196, 160, 138, 255), (172, 136, 116, 255)
    suit, suit2, trim = (46, 42, 58, 255), (36, 33, 46, 255), (150, 112, 220, 255)
    hair = (54, 40, 36, 255)
    d.rectangle((0, 0, 31, 15), fill=skin)
    d.rectangle((8, 0, 15, 7), fill=hair)          # top of head
    d.rectangle((0, 8, 31, 10), fill=hair)          # hairline all round
    d.rectangle((24, 8, 31, 15), fill=hair)         # back of head
    d.rectangle((0, 8, 1, 13), fill=hair); d.rectangle((22, 8, 23, 13), fill=hair)
    for x in (9, 13):
        d.point((x, 12), fill=(250, 250, 250, 255)); d.point((x + 1, 12), fill=(60, 52, 90, 255))
    d.line((10, 14, 13, 14), fill=shade)
    for box in [(16, 16, 39, 31), (40, 16, 55, 31), (32, 48, 47, 63), (0, 16, 15, 31), (16, 48, 31, 63)]:
        d.rectangle(box, fill=suit)
    d.rectangle((0, 20, 15, 31), fill=suit2); d.rectangle((16, 52, 31, 63), fill=suit2)
    d.line((23, 20, 23, 31), fill=trim); d.line((24, 20, 24, 31), fill=suit2)
    d.rectangle((44, 28, 47, 31), fill=skin); d.rectangle((36, 60, 39, 63), fill=skin)
    d.rectangle((40, 28, 55, 31), fill=skin); d.rectangle((32, 60, 47, 63), fill=skin)
    d.line((20, 20, 27, 20), fill=trim)
    return im


def part_quads():
    out = []
    for part, (pivot, cubes) in PARTS.items():
        for c in cubes:
            for q in cube_quads({'from': c['from_'], 'size': c['size'], 'uv': c['uv'],
                                 'inflate': c.get('inflate', 0)}, 64, 64):
                out.append([([p[0] + pivot[0], p[1] + pivot[1], p[2] + pivot[2]], uv) for p, uv in q])
    return out


class Scene:
    def __init__(self, size=256, yaw=200, pitch=-12, scale=None, center=(0, 4, 0)):
        self.size = size
        self.yaw, self.pitch = math.radians(yaw), math.radians(pitch)
        self.scale = scale or size / 44
        self.center = center
        self.color = np.zeros((size, size, 4), np.float32)
        self.depth = np.full((size, size), np.inf, np.float32)
        self.translucent = []

    def project(self, p):
        x, y, z = (p[i] - self.center[i] for i in range(3))
        cy, sy = math.cos(self.yaw), math.sin(self.yaw)
        x, z = x * cy - z * sy, x * sy + z * cy
        cp, sp = math.cos(self.pitch), math.sin(self.pitch)
        y, z = y * cp - z * sp, y * sp + z * cp
        return (self.size / 2 + x * self.scale, self.size / 2 + y * self.scale, z)

    def add(self, quads, texture, emissive=None, translucent=False, tint=1.0):
        tex = np.asarray(texture.convert('RGBA'), np.float32) / 255
        glow = np.asarray(emissive.convert('RGBA'), np.float32) / 255 if emissive else None
        for q in quads:
            if translucent:
                self.translucent.append((q, tex, glow))
            else:
                self.draw(q, tex, glow, False)

    def finish(self):
        def depth(item):
            return -sum(self.project(p)[2] for p, _ in item[0]) / 4
        for q, tex, glow in sorted(self.translucent, key=depth):
            self.draw(q, tex, glow, True)
        self.translucent = []
        img = np.clip(self.color * 255, 0, 255).astype(np.uint8)
        return Image.fromarray(img, 'RGBA')

    def draw(self, q, tex, glow, blend):
        pts = [self.project(p) for p, _ in q]
        uvs = [uv for _, uv in q]
        # World-space normal for lighting (double-sided: face the camera).
        a, b, c = (np.array(p, np.float32) for p, _ in q[:3])
        n = np.cross(b - a, c - a); ln = np.linalg.norm(n)
        if ln == 0:
            return
        n /= ln
        cy, sy = math.cos(self.yaw), math.sin(self.yaw)
        nx, nz = n[0] * cy - n[2] * sy, n[0] * sy + n[2] * cy
        cp, sp = math.cos(self.pitch), math.sin(self.pitch)
        ny, nz = n[1] * cp - nz * sp, n[1] * sp + nz * cp
        if nz > 0:
            nx, ny, nz = -nx, -ny, -nz
        # Two key lights similar to Minecraft's entity lighting, plus ambient.
        l1 = np.array([-.35, -.75, -.55]); l1 /= np.linalg.norm(l1)
        l2 = np.array([.6, -.3, -.4]); l2 /= np.linalg.norm(l2)
        nn = np.array([nx, ny, nz])
        light = min(1.0, .42 + .48 * max(0, nn @ l1) + .22 * max(0, nn @ l2))
        for tri in ((0, 1, 2), (0, 2, 3)):
            self.tri([pts[i] for i in tri], [uvs[i] for i in tri], tex, glow, light, blend)

    def tri(self, p, uv, tex, glow, light, blend):
        (x0, y0, z0), (x1, y1, z1), (x2, y2, z2) = p
        minx, maxx = max(0, int(math.floor(min(x0, x1, x2)))), min(self.size - 1, int(math.ceil(max(x0, x1, x2))))
        miny, maxy = max(0, int(math.floor(min(y0, y1, y2)))), min(self.size - 1, int(math.ceil(max(y0, y1, y2))))
        if minx > maxx or miny > maxy:
            return
        area = (x1 - x0) * (y2 - y0) - (x2 - x0) * (y1 - y0)
        if abs(area) < 1e-9:
            return
        xs, ys = np.meshgrid(np.arange(minx, maxx + 1) + .5, np.arange(miny, maxy + 1) + .5)
        w0 = ((x1 - xs) * (y2 - ys) - (x2 - xs) * (y1 - ys)) / area
        w1 = ((x2 - xs) * (y0 - ys) - (x0 - xs) * (y2 - ys)) / area
        w2 = 1 - w0 - w1
        inside = (w0 >= -1e-4) & (w1 >= -1e-4) & (w2 >= -1e-4)
        if not inside.any():
            return
        z = w0 * z0 + w1 * z1 + w2 * z2
        u = w0 * uv[0][0] + w1 * uv[1][0] + w2 * uv[2][0]
        v = w0 * uv[0][1] + w1 * uv[1][1] + w2 * uv[2][1]
        th, tw = tex.shape[:2]
        ti = np.clip((v * th).astype(int), 0, th - 1)
        tj = np.clip((u * tw).astype(int), 0, tw - 1)
        texel = tex[ti, tj]
        region = self.depth[miny:maxy + 1, minx:maxx + 1]
        keep = inside & (texel[..., 3] > .1) & (z < region)
        if not keep.any():
            return
        rgb = texel[..., :3] * light
        if glow is not None:
            g = glow[ti, tj]
            rgb = rgb * (1 - g[..., 3:4]) + g[..., :3] * g[..., 3:4]
        dst = self.color[miny:maxy + 1, minx:maxx + 1]
        if blend:
            a = texel[..., 3:4]
            out = dst[..., :3] * (1 - a) + rgb * a
            dst[..., :3] = np.where(keep[..., None], out, dst[..., :3])
            dst[..., 3] = np.where(keep, np.maximum(dst[..., 3], texel[..., 3]), dst[..., 3])
        else:
            dst[..., :3] = np.where(keep[..., None], rgb, dst[..., :3])
            dst[..., 3] = np.where(keep, 1, dst[..., 3])
            region[keep] = z[keep]


def place(model, quads, attach_offset=(0, 0, 0)):
    pivot = PARTS[model.attach][0]
    return [[([p[0] + pivot[0] + attach_offset[0], p[1] + pivot[1] + attach_offset[1],
               p[2] + pivot[2] + attach_offset[2]], uv) for p, uv in q] for q in quads]
