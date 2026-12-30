#!/usr/bin/env python3
"""Build a Modrinth pack (.mrpack) from a short list of project slugs. Standard library only.

  python3 build_pack.py pack.json out.mrpack [--lock pack.lock.json]
  python3 build_pack.py --check out.mrpack

pack.json: {"name": "Demo", "version": "1.0.0", "minecraft": "1.21.11", "fabric-loader": "0.20.1",
            "mods": ["fabric-api", {"slug": "sodium", "version": "mc1.21.11-0.8.12-fabric"}]}
Required dependencies are added by themselves. The lock file repeats the exact same versions next time.
"""
import argparse, json, re, sys, zipfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / 'vesper-modrinth-api/examples'))
import modrinth as mr  # noqa: E402

HOSTS = ('https://cdn.modrinth.com/', 'https://github.com/', 'https://raw.githubusercontent.com/', 'https://gitlab.com/')


def side(project, which):
    """Everything in the pack is needed on each side that can run it. "optional" would let a launcher skip a library."""
    return 'unsupported' if project[which + '_side'] == 'unsupported' else 'required'


def resolve(spec, lock, versions=mr.versions, call=mr.call):
    mc, chosen, problems = spec['minecraft'], {}, []
    queue = [(m, None) if isinstance(m, str) else (m['slug'], m.get('version')) for m in spec['mods']]
    queue = [(slug, want, 'your list') for slug, want in queue]
    while queue:
        slug, want, why = queue.pop(0)
        project = call('project/' + slug)
        if project is None:
            problems.append(f'{slug} ({why}): no such project')
            continue
        pid = project['id']
        if pid in chosen:
            if want and want not in (chosen[pid]['version']['version_number'], chosen[pid]['version']['id']):
                problems.append(f'{slug}: {why} wants {want}, but {chosen[pid]["version"]["version_number"]} is already chosen')
            continue
        want = want or lock.get(pid)
        found = versions(pid, mc, channels=('release', 'beta', 'alpha') if want else ('release',))
        version = next((v for v in found if not want or want in (v['version_number'], v['id'])), None)
        if version is None:
            problems.append(f'{slug} ({why}): ' + (f'version {want} is not for {mc}' if want else f'no release for {mc}'))
            continue
        chosen[pid] = {'project': project, 'version': version}
        for d in version['dependencies']:
            if d['dependency_type'] == 'required' and d['project_id']:
                queue.append((d['project_id'], d['version_id'], 'needed by ' + slug))
    for one in chosen.values():
        for d in one['version']['dependencies']:
            if d['dependency_type'] == 'incompatible' and d['project_id'] in chosen:
                problems.append(f"{one['project']['slug']} says it cannot run with {chosen[d['project_id']]['project']['slug']}")
    return chosen, problems


def index(spec, chosen):
    files = []
    for one in sorted(chosen.values(), key=lambda c: c['project']['slug']):
        f = mr.primary(one['version'])
        files.append({'path': 'mods/' + f['filename'], 'hashes': {k: f['hashes'][k] for k in ('sha1', 'sha512')},
                      'env': {s: side(one['project'], s) for s in ('client', 'server')},
                      'downloads': [f['url']], 'fileSize': f['size']})
    return {'formatVersion': 1, 'game': 'minecraft', 'versionId': spec['version'], 'name': spec['name'], 'files': files,
            'dependencies': {'minecraft': spec['minecraft'], 'fabric-loader': spec['fabric-loader']}}


def check(pack):
    """The same limits Vesper's importer (Modpack.java) has, so a bad pack fails here and not at a player."""
    bad = []
    with zipfile.ZipFile(pack) as z:
        data = json.loads(z.read('modrinth.index.json'))
        names = [n for n in z.namelist() if n != 'modrinth.index.json']
    if data.get('formatVersion') != 1 or data.get('game') != 'minecraft':
        bad.append('not a version 1 Minecraft pack')
    if set(data['dependencies']) - {'minecraft', 'fabric-loader'}:
        bad.append('Vesper only imports Fabric or vanilla packs')
    paths = [f['path'] for f in data['files']]
    for path in paths + names:
        for part in path.split('/'):
            if (not part and not path.endswith('/')) or part in ('.', '..') or re.search(r'[\\:<>"|?*\x00-\x1f]', part) or part.endswith((' ', '.')):
                bad.append('unsafe path ' + path)
    if len({p.lower() for p in paths}) != len(paths):
        bad.append('two files have the same path')
    for f in data['files']:
        if not re.fullmatch('[0-9a-f]{128}', f['hashes'].get('sha512', '')) or 'sha1' not in f['hashes']:
            bad.append(f['path'] + ': needs sha1 and sha512')
        if not f['downloads'] or not all(u.startswith(HOSTS) for u in f['downloads']):
            bad.append(f['path'] + ': download host not allowed in a Modrinth pack')
        if not 0 < f['fileSize'] <= 512 << 20:
            bad.append(f['path'] + ': bad size')
    return data, bad


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument('spec', nargs='?')
    p.add_argument('out')
    p.add_argument('--lock')
    p.add_argument('--check', action='store_true')
    a = p.parse_args()
    if not a.check:
        spec = json.loads(Path(a.spec).read_text())
        lock = json.loads(Path(a.lock).read_text()) if a.lock and Path(a.lock).is_file() else {}
        chosen, problems = resolve(spec, lock)
        if problems:
            sys.exit('Not built:\n- ' + '\n- '.join(problems))
        with zipfile.ZipFile(a.out, 'w', zipfile.ZIP_DEFLATED) as z:
            z.writestr('modrinth.index.json', json.dumps(index(spec, chosen), indent=1))
        if a.lock:
            Path(a.lock).write_text(json.dumps({k: v['version']['id'] for k, v in sorted(chosen.items())}, indent=1) + '\n')
    data, bad = check(a.out)
    if bad:
        sys.exit('Bad pack:\n- ' + '\n- '.join(bad))
    print(f"{data['name']}: {len(data['files'])} mods, pack is valid")
    for f in data['files']:
        print(' ', f['path'], f['env'])


if __name__ == '__main__':
    main()
