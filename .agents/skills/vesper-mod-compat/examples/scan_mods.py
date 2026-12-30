#!/usr/bin/env python3
"""Look through a Fabric mods folder without starting the game. Reads only. Standard library only.

  python3 scan_mods.py <mods folder>
  python3 scan_mods.py selftest

Finds: same file twice, same mod id twice, missing dependencies, declared "breaks", Sodium with VulkanMod.
CHECK means a "breaks" with a version range, which it does NOT judge: Fabric's rules for those are in VersionPredicate, which Vesper's Compatibility.java uses.
"""
import hashlib, io, json, sys, tempfile, zipfile
from pathlib import Path

BUILT_IN = {'minecraft', 'java', 'fabricloader', 'fabric-loader', 'mixinextras'}


def read(data, where, top=True, depth=0):
    """This jar's mod and the ones nested inside it."""
    try:
        with zipfile.ZipFile(io.BytesIO(data)) as z:
            # strict=False: some real mods have raw line breaks inside a string
            meta = json.loads(z.read('fabric.mod.json').decode('utf-8-sig'), strict=False)
            out = [{'id': meta['id'], 'version': str(meta.get('version', '?')), 'where': where, 'top': top,
                    'provides': meta.get('provides', []), 'depends': meta.get('depends', {}), 'breaks': meta.get('breaks', {})}]
            for j in meta.get('jars', []) if depth < 8 else []:
                out += read(z.read(j['file']), f'{where} > {Path(j["file"]).name}', False, depth + 1)
            return out
    except (KeyError, ValueError, zipfile.BadZipFile, AttributeError, TypeError) as e:
        return [{'error': f'{where}: not a readable Fabric mod ({type(e).__name__})'}]


def scan(folder):
    found, notes, seen = [], [], {}
    for p in sorted(Path(folder).glob('*.jar')):
        data = p.read_bytes()
        h = hashlib.sha512(data).hexdigest()
        if h in seen:
            notes.append(('CONFIRMED', f'{p.name} is the same file as {seen[h]}'))
            continue
        seen[h] = p.name
        found += read(data, p.name)
    notes += [('SUSPECTED', m['error']) for m in found if 'error' in m]
    mods = [m for m in found if 'error' not in m]
    have = {}
    for m in mods:
        for i in [m['id'], *m['provides']]:
            have.setdefault(i, []).append(m)
    for i, owners in sorted(have.items()):
        top = [m for m in owners if m['top'] and m['id'] == i]
        if len(top) > 1:  # nested copies are normal: the loader picks one version
            notes.append(('CONFIRMED', f'{i} is there twice: ' + ', '.join(m['where'] for m in top)))
    for m in mods:
        for d, want in m['depends'].items():
            if d not in have and d not in BUILT_IN:
                notes.append(('CONFIRMED', f"{m['id']} needs {d} {want}, which is missing"))
        for b, want in m['breaks'].items():
            for other in have.get(b, []):
                sure = want == '*' or want == ['*']
                notes.append(('CONFIRMED' if sure else 'CHECK', f"{m['id']} says it breaks with {b} {want}; {other['version']} is installed"))
    if 'sodium' in have and 'vulkanmod' in have:
        notes.append(('CONFIRMED', 'Sodium and VulkanMod are both installed. Vesper never runs them together'))
    return mods, sorted(set(notes))


def selftest():
    def jar(meta, **inside):
        b = io.BytesIO()
        with zipfile.ZipFile(b, 'w') as z:
            z.writestr('fabric.mod.json', json.dumps(meta))
            for name, data in inside.items():
                z.writestr(name, data)
        return b.getvalue()
    with tempfile.TemporaryDirectory() as d:
        d = Path(d)
        lib = jar({'id': 'lib', 'version': '1'})
        a = jar({'id': 'a', 'version': '1', 'depends': {'lib': '>=1', 'minecraft': '1.21.11'}, 'jars': [{'file': 'l'}]}, l=lib)
        (d / 'a.jar').write_bytes(a)
        (d / 'lib.jar').write_bytes(lib)
        assert scan(d)[1] == [], scan(d)[1]
        (d / 'copy of a.jar').write_bytes(a)
        (d / 'a2.jar').write_bytes(jar({'id': 'a', 'version': '2', 'depends': {'gone': '*'}, 'breaks': {'lib': '<1', 'oldname': '*'}}))
        (d / 'b.jar').write_bytes(jar({'id': 'b', 'version': '1', 'provides': ['oldname']}))
        (d / 'junk.jar').write_bytes(b'junk')
        text = '\n'.join(' '.join(n) for n in scan(d)[1])
        for part in ('same file', 'a is there twice', 'needs gone', 'CHECK a says it breaks with lib', 'CONFIRMED a says it breaks with oldname', 'junk.jar'):
            assert part in text, part + '\n' + text
    print('scan_mods.py verified.')


if __name__ == '__main__':
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    if sys.argv[1] == 'selftest':
        sys.exit(selftest())
    mods, notes = scan(sys.argv[1])
    print(len(mods), 'mods, counting nested ones')
    for level, text in notes:
        print(level, text)
    sys.exit(any(level == 'CONFIRMED' for level, _ in notes))
