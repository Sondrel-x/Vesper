import struct,zipfile,sys
# Tiny Remapper maps class and method references but the development jar also
# hard-codes Yarn names inside Mixin annotation strings and two shadow fields.
names={
'glTexture':'field_56974','glTextureView':'field_60597','textures':'field_5286','tickListeners':'field_5284',
'createTexture':'method_71142','width':'field_43113','height':'field_43114','create':'method_45848','reload':'method_65857',
'Lnet/minecraft/client/texture/ReloadableTexture;load(Lnet/minecraft/client/texture/NativeImage;)V':'Lnet/minecraft/class_10537;method_65856(Lnet/minecraft/class_1011;)V',
'registerTexture(Lnet/minecraft/util/Identifier;Lnet/minecraft/client/texture/AbstractTexture;)V':'method_4616(Lnet/minecraft/class_2960;Lnet/minecraft/class_1044;)V',
'getTexture(Lnet/minecraft/util/Identifier;)Lnet/minecraft/client/texture/AbstractTexture;':'method_4619(Lnet/minecraft/class_2960;)Lnet/minecraft/class_1044;'}
def utf(s):
 b=s.encode();return b'\x01'+struct.pack('>H',len(b))+b
seen=set()
with zipfile.ZipFile(sys.argv[1]) as src,zipfile.ZipFile(sys.argv[2],'w',compression=zipfile.ZIP_DEFLATED) as dst:
 for name in sorted(src.namelist()):
  if name.endswith('/'):continue
  b=src.read(name)
  if name.startswith('osmium/mixin/client/') and name.endswith('.class'):
   for k,v in names.items():
    if utf(k) in b:
     seen.add(k);b=b.replace(utf(k),utf(v))
  dst.writestr(zipfile.ZipInfo(name),b,compress_type=zipfile.ZIP_DEFLATED)
assert seen==set(names),set(names)-seen
