"""Build the self-contained launcher JAR: compiled classes, resources at the
archive root, and the contents of each vendor JAR (multi-release entries and
licenses kept, signatures and module-info dropped, service files merged)."""
import sys, zipfile
from pathlib import Path

out, classes, resources, vendor = map(Path, sys.argv[1:5])
entries, services = {}, {}
for jar in sorted(vendor.glob('*.jar')):
    with zipfile.ZipFile(jar) as z:
        for info in z.infolist():
            n = info.filename
            if info.is_dir() or n.endswith('module-info.class') or n == 'META-INF/MANIFEST.MF':
                continue
            if n.startswith('META-INF/') and n.rsplit('.', 1)[-1].upper() in ('SF', 'RSA', 'DSA', 'EC'):
                continue
            data = z.read(info)
            if n.startswith('META-INF/services/'):
                services.setdefault(n, []).append(data.strip())
                continue
            entries.setdefault(n, data)
for base in (classes, resources):
    for f in base.rglob('*'):
        if f.is_file():
            entries[f.relative_to(base).as_posix()] = f.read_bytes()
manifest = b'Manifest-Version: 1.0\r\nMain-Class: Vesper\r\nMulti-Release: true\r\n\r\n'
with zipfile.ZipFile(out, 'w', zipfile.ZIP_DEFLATED) as z:
    z.writestr('META-INF/MANIFEST.MF', manifest)
    for n, parts in sorted(services.items()):
        z.writestr(n, b'\n'.join(dict.fromkeys(parts)) + b'\n')
    for n in sorted(entries):
        z.writestr(n, entries[n])
legacy = [n for n in entries if n.lower().startswith('sonder')]
if legacy:
    raise SystemExit(f'legacy names in launcher archive: {legacy[:5]}')
print(f'{out}: {len(entries)+len(services)+1} entries')
