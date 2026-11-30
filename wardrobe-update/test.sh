set -euo pipefail
mkdir -p fixture/src/vesper/cosmetics fixture/hud fixture/app
cat > fixture/src/Engine.java <<'EOF'
public class Engine {
 public static boolean installHud(String h){return "4ba922dcdbdb02d9b7b75b4606b17c5aa39e115948f916784b24ec541521042fc9d9ff9b6c21030e848ede2061328974c7d0919a262b7042824bd5f45873fd3b".equals(h);}
 public static void main(String[] args) throws Exception {
    if(!installHud(args[0])||installHud("unrelated")) throw new AssertionError("upgrade");
    if(!java.lang.reflect.Modifier.isPublic(Class.forName("vesper.cosmetics.Wardrobe").getModifiers()))throw new AssertionError();
    Class.forName("vesper.cosmetics.mixin.TickMixin").getMethod("exercise").invoke(null);
 }
}
EOF
for c in Wardrobe Closet; do echo "package vesper.cosmetics; class $c { static void tick(){} }" > fixture/src/vesper/cosmetics/$c.java; done
for c in WearMixin TabMixin TickMixin; do echo "package vesper.cosmetics; public class $c { public static void exercise(){ Wardrobe.tick(); Closet.tick(); } }" > fixture/src/vesper/cosmetics/$c.java; done
javac -d fixture/hud fixture/src/vesper/cosmetics/*.java
printf '{"package":"vesper.cosmetics","client":["WearMixin","TabMixin","TickMixin"]}' > fixture/hud/vesper-wardrobe.mixins.json
javac -d fixture/app fixture/src/Engine.java
touch fixture/app/LauncherWardrobe.class
jar cf fixture/app/sonder-hud.jar -C fixture/hud .
original=$(sha512sum fixture/app/sonder-hud.jar | cut -d' ' -f1)
jar cf fixture/input.jar -C fixture/app .
cat VesperEntry.exe fixture/input.jar > fixture/original.exe
java -jar Update.jar fixture/original.exe VesperEntry.exe wardrobe-art.zip fixture/new.exe
python3 - <<'PY'
import struct, hashlib, zipfile, io, json
from pathlib import Path
data=Path('fixture/new.exe').read_bytes()
length=struct.unpack('<Q',data[-8:])[0]
app=data[-40-length:-40]
assert hashlib.sha256(app).digest()==data[-40:-8]
Path('fixture/fixed.jar').write_bytes(app)
with zipfile.ZipFile(io.BytesIO(app)) as z:
 h=z.read('sonder-hud.jar')
 Path('fixture/fixed-hud.jar').write_bytes(h)
with zipfile.ZipFile(io.BytesIO(h)) as z:
 c=json.loads(z.read('vesper-wardrobe.mixins.json'))
 assert c['package']=='vesper.cosmetics.mixin' and len(c['client'])==4
 assert all('vesper/cosmetics/mixin/'+m+'.class' in z.namelist() for m in c['client'])
 for id in ['aurora','ember','corona','binary']:
  model=json.loads(z.read('assets/vesper/models/item/wear_'+id+'.json'))
  assert len(model['elements'])>=8
PY
java -Xverify:all -cp fixture/fixed.jar:fixture/fixed-hud.jar Engine "$original"
