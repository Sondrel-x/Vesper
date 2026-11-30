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

# Four pixels per vanilla texel. The cape's two broad faces have independent woven borders.
from PIL import ImageOps
schemes2={
 'twilight':('#171531','#694980','#e6bed8'),'tide':('#122f46','#217f89','#baf0cd'),
 'solstice':('#492332','#bd6243','#ffe2a1'),'rose':('#302235','#984d65','#ffd4c2'),
 'midnight':('#121f38','#384d78','#a6d6ed'),'summit':('#243837','#55786b','#dce5bd'),
 'luna':('#213332','#699478','#e6dc9d'),'koi':('#272d39','#e37848','#f7e7cb'),
 'prism':('#26243d','#886ab9','#9ce8db'),'jay':('#1c2a43','#5f88ad','#dce1db')}
def motif(name,pal):
    base,mid,hi=pal
    im=Image.new('RGB',(40,64),base);d=ImageDraw.Draw(im)
    def path(points,c,w=1):d.line(points,fill=c,width=w)
    if name in ('twilight','midnight'):
        d.ellipse((10,8,29,27),fill=hi)
        d.ellipse((14,5,32,23),fill=base)
        for x,y in [(5,12),(31,6),(33,25),(8,32),(15,4)]:d.point((x,y),fill=hi)
        for n,(y,c) in enumerate([(39,mid),(49,base),(55,mid)]):
            d.polygon([(0,64),(0,y+4),(11,y-6+n),(16,y),(25,y-8),(39,y+1),(39,64)],fill=c)
    elif name=='tide':
        for k in range(3):
            y=21+k*11
            d.polygon([(0,y+8),(6,y+4),(12,y-3),(18,y-9),(24,y-9),(27,y-5),(22,y-6),(19,y-2),(22,y+2),(29,y+3),(39,y-1),(39,y+9),(0,y+9)],fill=mid)
            path([(3,y+6),(12,y-3),(18,y-9),(24,y-9),(26,y-6)],hi)
    elif name=='rose':
        path([(8,56),(17,40),(19,29),(22,20)],mid,2)
        for x,y in [(11,48),(16,36),(21,26)]:
            d.polygon([(x,y),(x-8,y-8),(x-2,y-7)],fill='#6c9477')
        for x,y in [(22,17),(12,30)]:
            d.polygon([(x-7,y-2),(x-4,y-7),(x+1,y-6),(x+6,y-4),(x+7,y+1),(x+2,y+7),(x-4,y+4)],fill=mid)
            path([(x-4,y-2),(x-1,y-4),(x+3,y-1),(x+1,y+2),(x-1,y+1)],hi)
    elif name=='solstice':
        d.ellipse((10,12,30,32),fill=hi)
        for y in [28,31,34]:path([(6,y),(34,y)],base)
        for y in (40,46,52):path([(2,y),(12,y-4),(23,y+1),(37,y-5)],mid,2)
    else:
        for y in (35,48):
            d.polygon([(2,58),(2,y+4),(15,y-7),(21,y),(26,y-13),(38,y+3),(38,58)],fill=mid)
            path([(18,y+3),(26,y-13),(29,y-7),(26,y-8),(23,y-4)],hi,2)
    d.rectangle((1,1,38,62),outline=mid)
    for x in (3,30):path([(x,5),(x+5,5),(x+5,3)],hi)
    path([(3,57),(12,57),(19,61),(27,57),(36,57)],hi)
    return im

with zipfile.ZipFile('wardrobe-art.zip','a',zipfile.ZIP_DEFLATED) as out:
    for name,pal in schemes2.items():
        base,mid,hi=pal
        sheet=Image.new('RGB',(256,128),base);icon=Image.new('RGBA',(80,80))
        if name in ('luna','koi','prism','jay'):
            d=ImageDraw.Draw(sheet)
            for x0 in range(0,256,40):
                for y0 in range(0,128,60):
                    if name=='luna':
                        for r,c in [(10,hi),(8,mid),(4,base)]:d.ellipse((x0+17-r,y0+22-r,x0+17+r,y0+22+r),fill=c)
                        for i in range(3):d.line((x0,y0+54,x0+38,y0+28+i*10),fill=mid,width=2)
                    elif name=='koi':
                        d.polygon([(x0,y0+3),(x0+15,y0),(x0+22,y0+7),(x0+16,y0+20),(x0+3,y0+22)],fill=hi)
                        d.polygon([(x0+11,y0+7),(x0+24,y0+2),(x0+35,y0+17),(x0+29,y0+30),(x0+19,y0+28)],fill=mid)
                        d.ellipse((x0+4,y0+38,x0+19,y0+52),fill=hi)
                    elif name=='prism':
                        for i,c in enumerate([mid,hi,'#c895bb']):d.polygon([(x0+2,y0+i*15),(x0+38,y0+5+i*15),(x0+28,y0+16+i*15)],fill=c)
                    else:
                        for i in range(4):
                            y=y0+i*14
                            d.polygon([(x0,y),(x0+38,y+11),(x0+30,y+16),(x0+3,y+5)],fill=mid)
                            d.line((x0+7,y+4,x0+31,y+12),fill=hi,width=2)
            shape=Image.new('L',(80,80));sd=ImageDraw.Draw(shape)
            for side in [-1,1]:
                sd.polygon([(40+side*x,y) for x,y in [(2,17),(13,9),(33,13),(29,42),(22,62),(11,72),(3,49)]],fill=255)
            icon.paste(sheet.crop((0,0,80,80)),(0,0),shape)
        else:
            tile=motif(name,pal)
            sheet.paste(tile,(4,4));sheet.paste(ImageOps.mirror(tile),(48,4));icon.paste(tile,(20,8))
        out.writestr('assets/vesper/textures/wear/'+name+'.png',png(sheet))
        out.writestr('assets/vesper/textures/gui/sprites/wardrobe/'+name+'.png',png(icon))
