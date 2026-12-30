#!/usr/bin/env python3
"""Vesper's hardware rules as a small table, to explain or check a pick. Mirrors Hardware.java, PerformanceChoices.java
and GpuRenderer.java at 3a5e820; the Java code is the truth. Standard library only.

  python3 pick_mods.py --threads 12 --ram 16 --gpu "NVIDIA GeForce RTX 5060" --vram 8192 [--integrated] [--mac-arm]
  python3 pick_mods.py selftest
"""
import argparse, re, sys
from dataclasses import dataclass


@dataclass
class PC:
    threads: int
    ram: int                 # GB
    gpu: str = ''            # '' = not detected
    vram: int = 0            # MB, 0 = unknown
    integrated: bool = False
    mac_arm: bool = False

    @property
    def dedicated(self):
        return bool(self.gpu) and not self.integrated


def tier(pc):
    strong = pc.ram >= 16 if pc.mac_arm else pc.dedicated and (pc.vram == 0 or pc.vram >= 6000)
    weak = not pc.mac_arm and not pc.dedicated
    if pc.threads >= 8 and pc.ram >= 16 and strong:
        return 2
    if pc.threads <= 4 or pc.ram < 8 or weak and pc.ram < 16:
        return 0
    return 1


def mesh_shaders(name):
    """NVIDIA Turing or newer by name. A name match is only a hint; the driver has the last word."""
    n = name.lower()
    return bool(re.search(r'\brtx\b|gtx 16\d\d|\bmx(4[5-9]|5[0-7])0|quadro t', n))


def pick(pc, preset='optimal'):
    """(mod, use it, why). Nothing here changes render distance or quality; the player can override all of it."""
    small = preset == 'competitive'
    out = [('Sodium + Lithium + core set', True, 'every profile')]
    out.append(('C2ME', not small and pc.threads > 4,
                'left out of Competitive' if small else f'{pc.threads} threads' + ('' if pc.threads > 4 else ', needs more than 4')))
    nvidium = preset == 'optimal' and pc.dedicated and not pc.mac_arm and mesh_shaders(pc.gpu)
    out.append(('Nvidium', nvidium, 'mesh shader card' if nvidium else 'Optimal preset on an NVIDIA mesh shader card only'))
    ok = pc.ram >= 8 and pc.threads >= 4 and (pc.dedicated or pc.mac_arm)
    out.append(('Distant terrain', ok and preset == 'distant', 'offered, never pushed' if ok else 'needs 8 GB, 4 threads and a real graphics card'))
    return out


def selftest():
    desktop, laptop = PC(12, 16, 'NVIDIA GeForce RTX 5060', 8192), PC(22, 16, 'Intel(R) Arc(TM) Graphics', 0, True)
    old = PC(4, 8, 'Intel(R) UHD Graphics 620', 0, True)
    assert [tier(p) for p in (desktop, laptop, old, PC(8, 16, mac_arm=True), PC(8, 16, 'GTX 1050', 2048), PC(8, 12, '', 0))] == [2, 1, 0, 2, 1, 0]
    on = lambda p, preset='optimal': {m for m, use, _ in pick(p, preset) if use} - {'Sodium + Lithium + core set'}
    assert on(desktop) == {'C2ME', 'Nvidium'} and on(laptop) == {'C2ME'} and on(old) == set()
    assert on(desktop, 'competitive') == set() and on(desktop, 'distant') == {'C2ME', 'Distant terrain'} and on(old, 'distant') == set()
    assert mesh_shaders('GeForce GTX 1660') and not mesh_shaders('GeForce GTX 1080') and not mesh_shaders('Radeon RX 6600')
    print('pick_mods.py verified.')


if __name__ == '__main__':
    if sys.argv[1:] == ['selftest']:
        sys.exit(selftest())
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument('--threads', type=int, required=True)
    p.add_argument('--ram', type=int, required=True)
    p.add_argument('--gpu', default='')
    p.add_argument('--vram', type=int, default=0)
    p.add_argument('--integrated', action='store_true')
    p.add_argument('--mac-arm', action='store_true')
    p.add_argument('--preset', choices=('optimal', 'distant', 'competitive'), default='optimal')
    a = vars(p.parse_args())
    preset = a.pop('preset')
    pc = PC(**a)
    print('Tier:', ('entry level', 'mid range', 'high end')[tier(pc)])
    for mod, use, why in pick(pc, preset):
        print('yes' if use else 'no ', mod, '-', why)
