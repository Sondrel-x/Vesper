from pathlib import Path
from zipfile import ZipFile
from io import BytesIO
import json,sys
import shared_hud
import package_content
from tempfile import TemporaryDirectory
with TemporaryDirectory() as tmp:
    menu=Path(tmp)/'menu.jar'
    with ZipFile(menu,'w') as z:
        z.writestr('vesper-mobile.mixins.json',json.dumps(dict(package='dev.sondrel.mobile',client=['MenuButtonMixin','VoiceTouchMixin'])))
        for n in ['mobile/MenuButtonMixin','mobile/VoiceTouchMixin','vesperui/MobileMenu','vesperui/MobileVoice']:
            z.writestr('dev/sondrel/'+n+'.class',b'x')
    package_content.check_menu(menu)
    with ZipFile(menu,'a') as z:z.writestr('dev/sondrel/mobile/MobileMenu.class',b'x')
    try:package_content.check_menu(menu)
    except ValueError as e:assert 'Mixin package' in str(e)
    else:raise AssertionError()
p=Path(sys.argv[1])
b=shared_hud.payload(p)
assert shared_hud.payload(p)==b
with ZipFile(BytesIO(b)) as z:
    assert not z.testzip()
    mod=json.loads(z.read('fabric.mod.json'))
    assert 'entrypoints' not in mod
    assert not any(n.startswith(('vesper/play/','vesper-play.','vesper/engine/','vesper/render/')) for n in z.namelist())
    for name in mod['mixins']:
        c=json.loads(z.read(name))
        for group in ['client','mixins']:
            for x in c.get(group,[]):assert (c['package']+'.'+x).replace('.','/')+'.class' in z.namelist()
    print('mobile archive checks passed',len(b),mod['mixins'])
