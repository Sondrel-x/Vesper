#!/usr/bin/env python3
"""Small Modrinth v2 client: batch first, checksum always, wait when told to. Standard library only.

  python3 modrinth.py versions sodium --mc 1.21.11       releases for one project, newest first
  python3 modrinth.py jars <folder> --mc 1.21.11         which jars does Modrinth know, and is there a newer release
  python3 modrinth.py selftest                           offline checks
"""
import argparse, hashlib, json, os, sys, tempfile, time, urllib.error, urllib.parse, urllib.request
from pathlib import Path

API = 'https://api.modrinth.com/v2/'
# Modrinth requires a user agent that names the app. No personal data in it.
AGENT = 'vesper-tools/1.0'


def call(path, params=None, body=None, tries=4, opener=urllib.request.urlopen, sleep=time.sleep):
    """GET, or POST when body is given. Lists in params are sent as JSON arrays, as the API wants."""
    url = API + path
    if params:
        url += '?' + urllib.parse.urlencode({k: v if isinstance(v, str) else json.dumps(v) for k, v in params.items()})
    data = None if body is None else json.dumps(body).encode()
    for attempt in range(1, tries + 1):
        request = urllib.request.Request(url, data, {'User-Agent': AGENT, 'Content-Type': 'application/json'})
        try:
            with opener(request, timeout=30) as r:
                return json.load(r)
        except urllib.error.HTTPError as e:
            if e.code == 404:
                return None
            if attempt == tries or e.code != 429 and e.code < 500:  # 410 = this API version is gone: stop
                raise
            sleep(min(60, int(e.headers.get('X-Ratelimit-Reset') or 2 ** attempt)))
        except urllib.error.URLError:
            if attempt == tries:
                raise
            sleep(2 ** attempt)


def versions(project, mc, loader='fabric', channels=('release',)):
    found = call(f'project/{urllib.parse.quote(project)}/version', {'loaders': [loader], 'game_versions': [mc]})
    if found is None:
        raise LookupError(f'{project}: no such project')
    good = [v for v in found if v['version_type'] in channels]
    return sorted(good, key=lambda v: v['date_published'], reverse=True)


def primary(version):
    """The primary file, or the first one when none is marked."""
    files = version['files']
    return next((f for f in files if f['primary']), files[0])


def digest(path, algorithm='sha512'):
    with open(path, 'rb') as f:
        return hashlib.file_digest(f, algorithm).hexdigest()


def download(file, folder, opener=urllib.request.urlopen):
    """Temp file, size and SHA-512 check, then rename. A bad download never gets the real name."""
    name = file['filename']
    if Path(name).name != name or '\\' in name or name in ('', '.', '..'):
        raise ValueError(f'unsafe file name {name!r}')
    target = Path(folder) / name
    want = file['hashes']['sha512']
    if target.is_file() and digest(target) == want:
        return target
    if not file['url'].startswith('https://'):
        raise ValueError('not https: ' + file['url'])
    fd, tmp = tempfile.mkstemp(dir=folder, suffix='.part')
    try:
        with os.fdopen(fd, 'wb') as out, opener(urllib.request.Request(file['url'], headers={'User-Agent': AGENT}), timeout=60) as r:
            left = file['size']
            while chunk := r.read(65536):
                left -= len(chunk)
                if left < 0:
                    raise IOError(name + ' is larger than declared')
                out.write(chunk)
        if left or digest(tmp) != want:
            raise IOError(name + ' does not match its size or checksum')
        os.replace(tmp, target)
    finally:
        Path(tmp).unlink(missing_ok=True)
    return target


def jars(folder, mc, loader='fabric'):
    hashes = {digest(p): p.name for p in sorted(Path(folder).glob('*.jar'))}
    if not hashes:
        return []
    ask = {'hashes': list(hashes), 'algorithm': 'sha512'}
    known = call('version_files', body=ask)
    newer = call('version_files/update', body=ask | {'loaders': [loader], 'game_versions': [mc]})
    rows = []
    for h, name in hashes.items():
        now, latest = known.get(h), newer.get(h)
        rows.append((name, now and now['version_number'], latest and latest['version_number'], latest and latest['version_type']))
    return rows


def selftest():
    import io
    slept, seen = [], []

    class Reply(io.BytesIO):
        pass

    def flaky(request, timeout):
        seen.append(request.full_url)
        if len(seen) == 1:
            raise urllib.error.HTTPError(request.full_url, 429, 'slow down', {'X-Ratelimit-Reset': '7'}, None)
        return Reply(b'[]')
    assert call('x', {'loaders': ['fabric']}, opener=flaky, sleep=slept.append) == [] and slept == [7]
    assert seen[0].endswith('x?loaders=%5B%22fabric%22%5D')

    def gone(request, timeout):
        raise urllib.error.HTTPError(request.full_url, 410, 'gone', {}, None)
    try:
        call('x', opener=gone, sleep=slept.append)
        raise SystemExit('410 must stop')
    except urllib.error.HTTPError:
        assert slept == [7]
    good = b'jar'
    f = {'filename': 'a.jar', 'url': 'https://x/a.jar', 'size': 3, 'hashes': {'sha512': hashlib.sha512(good).hexdigest()}}
    with tempfile.TemporaryDirectory() as d:
        for bad, why in ((b'jaR', 'checksum'), (b'jars', 'larger'), (b'ja', 'size')):
            try:
                download(f, d, opener=lambda *a, **k: Reply(bad))
                raise SystemExit('accepted a bad file: ' + why)
            except IOError:
                assert not list(Path(d).iterdir())
        assert download(f, d, opener=lambda *a, **k: Reply(good)).read_bytes() == good
        for name in ('../a.jar', 'x/a.jar', 'x\\a.jar', '..'):
            try:
                download(f | {'filename': name}, d)
                raise SystemExit('accepted ' + name)
            except ValueError:
                pass
    print('modrinth.py: offline checks passed')


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    s = p.add_subparsers(dest='cmd', required=True)
    for name, arg in (('versions', 'project'), ('jars', 'folder')):
        q = s.add_parser(name)
        q.add_argument(arg)
        q.add_argument('--mc', default='1.21.11')
    s.add_parser('selftest')
    a = p.parse_args()
    if a.cmd == 'selftest':
        return selftest()
    if a.cmd == 'versions':
        for v in versions(a.project, a.mc):
            print(v['date_published'][:10], v['version_number'], primary(v)['filename'])
    else:
        for name, now, latest, kind in jars(a.folder, a.mc):
            note = 'not on Modrinth' if not now else 'newest' if now == latest else f'{latest} ({kind}) exists' if latest else 'no build for this version'
            print(f'{name}: {note}')


if __name__ == '__main__':
    main()
