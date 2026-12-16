"""python3 zoom.py out.png texture[:#rgb,...] ... : show textures enlarged for pixel review."""
import sys
from PIL import Image
from vcm import Texture, CHANNELS
ims=[]
for spec in sys.argv[2:]:
    name,*rest=spec.split(':')
    colors={'primary':'#d8d2e6','secondary':'#c9a24a','accent':'#8a5cff','glow':'#ffe9a8'}
    if rest: colors.update(dict(zip(CHANNELS,('#'+h for h in rest[0].split(',') if h))))
    t=Texture(name);im=t.image(colors);ims.append(im.resize((im.width*8,im.height*8),Image.NEAREST))
W=sum(i.width+16 for i in ims);H=max(i.height for i in ims)
out=Image.new('RGBA',(W,H),(40,36,52,255));x=0
for i in ims: out.alpha_composite(i,(x,0));x+=i.width+16
out.save(sys.argv[1])
