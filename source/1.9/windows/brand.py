"""Normalize the pinned legacy distribution in the Windows staging directory."""
import re
import sys
from pathlib import Path
from PIL import Image

src = Path(sys.argv[1])
logo = Path('assets/vesper-logo.png')
(src/'installer/Sonder.ico').unlink()
Image.open(logo).convert('RGBA').save(src/'installer/Vesper.ico', sizes=[(n,n) for n in (16,24,32,48,64,128,256)])
(src/'resources/sonder.png').unlink()
(src/'resources/vesper.png').write_bytes(logo.read_bytes())
for name in ('resources/sonder-public.properties','resources/sonder-hud.jar','vendor/sonder-flatlaf.jar'):
    (src/name).rename(src/name.replace('sonder','vesper'))

# Retain the old Fabric mod ID and its Java package for mod compatibility.
for f in (src/'src').glob('*.java'):
    if f.name == 'ProfileUpgrade.java':
        continue
    s = f.read_text()
    for old,new in [('Sonder-HUD.jar','Vesper-HUD.jar'),('sonder.properties','vesper.properties'),
                    ('SONDER_EXECUTABLE','VESPER_EXECUTABLE'),('SONDER_PACKS','VESPER_PACKS'),
                    ('SonderLauncher/0.4','VesperLauncher/2.1'),('/sonder.png','/vesper.png'),
                    ('/sonder-public.properties','/vesper-public.properties'),('/sonder-hud.jar','/vesper-hud.jar'),
                    ('"sonder-"','"vesper-"'),('instances/sonder-','instances/vesper-'),('.sonder-install-','.vesper-install-')]:
        s = s.replace(old,new)
    s = re.sub(r'\bSonder\b','Vesper',s)
    f.write_text(s)
(src/'src/Sonder.java').rename(src/'src/Vesper.java')
