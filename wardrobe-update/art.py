from PIL import Image, ImageDraw
import json, zipfile, io, math
from pathlib import Path

def png(im):
    b=io.BytesIO()
    im.save(b,'PNG')
    return b.getvalue()
def cube(x,y,z,X,Y,Z,c):
    return ((x,y,z),(X,Y,Z),c)

def model(kind):
    parts=[]
    def box(*args): parts.append(cube(*args))
    if kind in ('aurora','corona'):
        y=17 if kind=='aurora' else 14
        box(0,y,0,16,y+1.6,1.1,0);box(0,y,14.9,16,y+1.6,16,0)
        box(0,y,1,1.1,y+1.6,15,0);box(14.9,y,1,16,y+1.6,15,0)
        for x in (1,5,9,13):
            for z in (.1,15):
                h=2+(x in (5,9))*1.5
                box(x,y+1,z,x+1.4,y+h,z+.9,1)
                box(x+.25,y+h,z+.1,x+1.1,y+h+.8,z+.8,2)
        box(6.8,y-.8,-.65,9.2,y+1.6,.4,2)
    elif kind=='ember':
        for right in (False,True):
            def horn(x,y,z,X,Y,Z,c):
                if right:x,X=16-X,16-x
                box(x,y,z,X,Y,Z,c)
            horn(-.8,12,5,2.3,15.8,9.4,0)
            horn(-2.4,14.3,5.4,.5,17.7,9.2,1)
            horn(-3.2,16.6,6.4,-.9,20,9.6,0)
            horn(-2.5,19,7.2,-1.2,21.5,9.4,2)
    else:
        for right in (False,True):
            for i in range(4):
                x=.3+i*.55;X=5.5-i*.65
                if right:x,X=16-X,16-x
                box(x,14+i*1.6,5.5+i*.4,X,16+i*1.55,8.5+i*.4,0 if i<3 else 2)
                if i<3:box(x+.5,14.5+i*1.6,5.3+i*.4,X-.5,15.6+i*1.6,5.6+i*.4,1)
    return parts
schemes={'aurora':('#245d64','#8aeac9','#eafee1'),'ember':('#542c3e','#b75537','#ffce86'),
         'corona':('#765131','#ebba62','#85f0dc'),'binary':('#44375e','#aa80a4','#e6d1ff')}
faces={'north':(0,1,5,4),'east':(1,2,6,5),'south':(2,3,7,6),'west':(3,0,4,7),'up':(4,5,6,7),'down':(3,2,1,0)}
def thumb(parts,palette):
    im=Image.new('RGBA',(80,80))
    d=ImageDraw.Draw(im)
    polygons=[]
    for (x,y,z),(X,Y,Z),c in parts:
        points=[(x,y,z),(X,y,z),(X,y,Z),(x,y,Z),(x,Y,z),(X,Y,z),(X,Y,Z),(x,Y,Z)]
        for face,k in [('north',.94),('east',.72),('up',1.12)]:
            pts=[points[j] for j in faces[face]]
            rgb=bytes.fromhex(palette[c][1:])
            tint=tuple(min(255,round(v*k)) for v in rgb)
            xy=[(40+(a-8)*2.5+(b-8)*.95,47-(h-16)*2.9+(b-8)*.73-(a-8)*.21) for a,h,b in pts]
            depth=sum(a*.4-b+h*.22 for a,h,b in pts)
            polygons.append((depth,xy,tint))
    for _,xy,tint in sorted(polygons,key=lambda a:a[0]):d.polygon(xy,fill=tint)
    return im
with zipfile.ZipFile('wardrobe-art.zip','w',zipfile.ZIP_DEFLATED) as out:
    for kind,palette in schemes.items():
        parts=model(kind)
        textures={}
        for c,color in enumerate(palette):
            key=f'wear_{kind}_{c}'
            textures[str(c)]='vesper:item/'+key
            tile=Image.new('RGB',(16,16),color)
            d=ImageDraw.Draw(tile)
            rgb=bytes.fromhex(color[1:])
            d.line((0,0,15,0),fill=tuple(min(255,v+18) for v in rgb))
            out.writestr('assets/vesper/textures/item/'+key+'.png',png(tile))
        textures['particle']=textures['0']
        elements=[{'from':a,'to':b,'faces':{face:{'texture':'#'+str(c),'uv':[0,0,16,16]} for face in faces}} for a,b,c in parts]
        key='wear_'+kind
        out.writestr('assets/vesper/models/item/'+key+'.json',json.dumps({'textures':textures,'elements':elements,
            'display':{'head':{'translation':[0,0,0],'scale':[.92,.92,.92]}}}))
        out.writestr('assets/vesper/items/'+key+'.json',json.dumps({'model':{'type':'minecraft:model','model':'vesper:item/'+key}}))
        out.writestr('assets/vesper/textures/gui/sprites/wardrobe/'+kind+'.png',png(thumb(parts,palette)))
    for file in Path('wear-classes').rglob('*.class'):out.write(file,file.relative_to('wear-classes'))
