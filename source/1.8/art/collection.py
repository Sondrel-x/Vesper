"""Bake the Constellation collection. Runtime only loads meshes for equipped pieces."""
import colorsys
import math
import struct
from pathlib import Path
from PIL import Image, ImageDraw, ImageOps

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / 'hud/resources/assets/vesper'
GROUPS = {
    'Capes': 'Lantern Vigil|Silver Compass|Blood Eclipse|Moth Chapel|Pearl Tide|Glass Orchard|Winter Spire|Scarlet Oath|Asterfall|Opal Gate|Sable Rose|Sunken Crown|Storm Pennant|Gilded Arrow|Star Chart|Witchlight|Hollow Bell|Ember Key|Snow Herald|Lunar Seal',
    'Wings': 'Storm Kestrel|Copper Dragon|Silk Luna|Crystal Kite|Velvet Raven|Aurora Bat|Solstice Moth|Glass Seraph|Ash Harrier|Briar Drake|Dusk Swallowtail|Glacier Shard|Tide Heron|Saffron Wyvern|Ink Atlas|Star Blades|Night Falcon|Orchid Wyrm|Lantern Silk|Prism Flight',
    'Headwear': 'Obsidian Tines|Sapphire Spires|Violet Fox|Gilt Tiara|Rose Antlers|Ice Circlet|Ember Jackal|Tide Diadem|Silver Stag|Garnet Crest|Dusk Lynx|Solar Laurel|Briar Tines|Jade Spires|Frost Hare|Ash Tiara|Copper Stag|Pearl Crest|Onyx Kitsune|Star Diadem',
    'Trails': 'Fireflies|Rune Sparks|Moon Dust|Petal Drift|Cold Stars|Golden Needles|Eclipse Dust|Lotus Wake|Starlings|Frost Shards|Halo Wake|Briar Bloom|Amber Stars|Tide Runes|Silver Bubbles|Ash Blossom|Violet Flare|Garnet Rain|Jade Rings|Dawn Petals',
    'Halos': 'Astral Ring|Cinder Orbit|Glass Rosary|Solar Dial|Moon Pearls|Thorn Halo|Frost Dial|Jade Orbit|Dusk Corona|Amber Beads|Violet Ring|Copper Suns|Lotus Orbit|Tidal Halo|Gilded Dial|Witch Crown|Blood Moon|Opal Ring|Snow Pearls|Void Orbit',
    'Companions': 'Dusk Owl|Amber Fox|Jade Drake|Snow Hare|Rose Wisp|Frost Owl|Cinder Fox|Tide Drake|Velvet Hare|Astral Wisp|Barn Owl|Pearl Fox|Copper Drake|Briar Hare|Lantern Wisp|Night Owl|Silver Fox|Amethyst Drake|Dune Hare|Ember Wisp',
}
HUES = [261,24,166,207,346,187,40,273,209,91,318,47,19,155,223,292,355,33,178,250]

def palette(index, group):
    h = ((HUES[index] + group * 11) % 360) / 360
    return [tuple(round(c*255) for c in colorsys.hsv_to_rgb((h+shift)%1,s,v))
            for shift,s,v in [(-.03,.55,.16),(0,.62,.38),(0,.58,.70),(.02,.39,.91),(.07,.15,1)]]

def blank(size):
    return Image.new('RGBA',size)

def mark(draw, x, y, r, i, colors):
    dark, _, mid, light, tip = colors
    shape = i % 5
    if shape == 0:
        points = [(x+math.cos(k*math.pi/4)*r*(1 if k%2==0 else .28),
                   y+math.sin(k*math.pi/4)*r*(1 if k%2==0 else .28)) for k in range(8)]
        draw.polygon(points,fill=light,outline=mid)
    elif shape == 1:
        draw.polygon([(x,y-r),(x+r*.65,y),(x,y+r),(x-r*.65,y)],fill=mid,outline=light)
        draw.line((x,y-r+1,x,y+r-1),fill=tip)
    elif shape == 2:
        draw.ellipse((x-r,y-r,x+r,y+r),outline=light,width=max(1,int(r/3)))
        draw.arc((x-r+2,y-r+2,x+r-2,y+r-2),5,120,fill=mid)
    elif shape == 3:
        for dx,dy in [(0,-1),(1,0),(0,1),(-1,0)]:
            cx,cy=x+dx*r*.52,y+dy*r*.52
            draw.ellipse((cx-r*.46,cy-r*.46,cx+r*.46,cy+r*.46),fill=mid,outline=light)
    else:
        draw.polygon([(x-r,y+r*.6),(x-r*.8,y-r*.65),(x-r*.3,y),(x,y-r),(x+r*.4,y),(x+r,y-r*.6),(x+r*.8,y+r*.6)],fill=mid,outline=light)
    draw.point((x,y),fill=tip)

def cape(i,c):
    face=Image.new('RGBA',(40,64),c[0]); d=ImageDraw.Draw(face)
    for x in range(3,39,6):
        d.line((x,1,x-2,62),fill=tuple((a*4+b)//5 for a,b in zip(c[0],c[1])))
    d.rectangle((1,1,38,62),outline=c[1])
    for y in (5,52):
        for x in range(3,37,4):
            height=2+(i//5)
            d.line([(x,y),(x+2,y+height),(x+4,y)],fill=c[3])
    r=11+i//5
    d.arc((19-r,26-r,19+r,26+r),30+i*6,289+i*6,fill=c[2],width=2)
    mark(d,19,26,8,i,c)
    for j in range(1+i//5): mark(d,19+(j-i//10)*4,45+(j%2)*2,2,i+1,c)
    atlas=Image.new('RGBA',(256,128),c[0]);atlas.paste(face,(4,4));atlas.paste(ImageOps.mirror(face),(48,4))
    return atlas,face

def wings(i,c):
    side=blank((96,96));d=ImageDraw.Draw(side);n=4+i//4;kind=i%4
    for j in reversed(range(n)):
        t=(j+1)/n
        end=(int(22+71*t),int(89-64*t+(8 if kind==1 else 0)*math.sin(j)))
        if kind==0:
            root=(int(6+25*t),int(40-16*t)); points=[root,(end[0]-9,end[1]-12),end,(end[0]-16,end[1]+2),(1,47)]
        elif kind==1:
            points=[(1,46),(42,10+i//4),(end[0],end[1]-8),(end[0]-6,end[1]-1),(end[0]-12,end[1]+8)]
        elif kind==2:
            root=(2,48); end=(int(42+50*t),int(88-84*t))
            points=[root,(end[0]-21,end[1]-3),(end[0]-7,end[1]-6),end,(end[0]+1,end[1]+9),(end[0]-10,end[1]+16)]
        else:
            points=[(2,47),(end[0]-14,end[1]-9),end,(end[0]-10,end[1]+12)]
        d.polygon(points,fill=c[1+j%2],outline=c[0]);d.line([(4,46),end],fill=c[3])
        if kind==2:mark(d,end[0]-10,end[1]+4,3,j,c)
    atlas=blank((192,96))
    for j in range(3):
        strip=ImageOps.mirror(side.crop((32*j,0,32*j+32,96)))
        for k in (0,32):atlas.paste(strip,(64*j+k,0))
    pair=blank((192,96));pair.paste(ImageOps.mirror(side));pair.paste(side,(96,0))
    return atlas,pair

def accessory(group,i,c):
    boxes=[]
    def box(col,x,y,z,w,h,depth):boxes.append((col,x,y,z,w,h,depth))
    k=i//4
    if group=='Halos':
        n=10+2*(i%4)
        for j in range(n):
            a=j*math.tau/n
            x,z=5.3*math.cos(a),4.8*math.sin(a)
            y=-12-.4*math.sin(a*(1+i//5))
            box(1+j%3,x-.6,y,z-.6,1.3,.55+(j%3==0)*.55,1.3)
            if j%4==0:box(4,x-.3,y-.65,z-.3,.65,.65,.65)
    elif group=='Headwear':
        for s in (-1,1):
            for j in range(4+k%3):
                if i%4==0:x,y,z=4+j*.65,-8-j*.94,-.2+j*.28
                elif i%4==1:x,y,z=1.2+j*.85,-8-abs(math.sin(j*2))*(2+k*.32),-4.15
                elif i%4==2:x,y,z=2.4+j*.48,-8-j*.78,-1.5
                else:x,y,z=1+j*.78,-8-math.sin(j*.8)*1.6,-4.35+j*.23
                width=max(.65,2.4-j*.34)
                box(min(4,1+j//2),s*x-width/2,y-1,z,width,2.1,1.4)
                if i%4==0 and j==2:box(3,s*x-1,y-2.5,z,1,2.6,1)
        if i%2:box(4,-.85,-9,-4.65,1.7,1.8,1)
    else:
        # Anchored on the shoulder, clear of the helmet and outside the torso.
        x,y,z=6,-1.2,-.6
        kind=i%5
        box(1,x-1.45,y-2,z-1,2.9,2.5,2.2)
        box(2,x-1.65,y-4.5,z-1.5,3.3,2.8,2.6)
        for s in (-1,1):
            box(4,x+s*.9-.22,y-3.6,z-1.65,.48,.55,.25)
            if kind in (0,1,3):box(3,x+s*1.05-.38,y-5.15-(kind==3)*1.35,z-.7,.8,1+(kind==3)*1.35,.85)
            if kind in (0,2,4):box(2,x+s*1.8-.45,y-2.9,z,.95,1.7+(kind==2)*.7,1.2)
        if kind==0:box(3,x-.32,y-3.2,z-2,.64,.65,.8)
        if kind in (1,2,3):box(3,x-.65,y-.9,z+1,1.3,1.2,1.2+kind*.45)
        if kind==4:box(4,x-.55,y-5.5,z-.45,1.1,1.3,1.1)
        box(3,x-.62,y-1.85,z-1.15,1.24,.85,.3)
    atlas=Image.new('RGB',(128,256))
    for j,color in enumerate(c):ImageDraw.Draw(atlas).rectangle((0,j*8,127,j*8+7),fill=color)
    # Draw the icon from the same boxes as the in-game model using an orthographic view.
    icon=blank((160,160));d=ImageDraw.Draw(icon)
    def proj(x,y,z):return (80+6*x-2*z,90+6*y+2*z)
    for color,x,y,z,w,h,l in sorted(boxes,key=lambda b:-b[3]):
        for coords,n in [([(x,y,z),(x,y,z+l),(x+w,y,z+l),(x+w,y,z)],min(4,color+1)), ([(x+w,y,z),(x+w,y,z+l),(x+w,y+h,z+l),(x+w,y+h,z)],max(0,color-1)), ([(x,y,z),(x+w,y,z),(x+w,y+h,z),(x,y+h,z)],color)]:
            d.polygon([proj(*p) for p in coords],fill=c[n])
    return atlas,icon.crop(icon.getbbox()), boxes

def refresh_originals():
    from flight import paint
    wing_styles = [
        ('luna', ['171722','333044','514765','82789c','bec8e2']),
        ('koi', ['311d2a','73323a','ad5043','ee8854','ffdd93']),
        ('prism', ['241f38','4d3566','825482','c590b8','f3d8be']),
        ('jay', ['1a283c','304a69','54769b','94bbce','d5f4ea']),
    ]
    def save_icon(key,icon):
        icon=icon.crop(icon.getbbox())
        icon.thumbnail((60,54),Image.Resampling.LANCZOS)
        thumb=blank((64,64));thumb.paste(icon,((64-icon.width)//2,(64-icon.height)//2))
        for path in [ROOT/'resources/wardrobe-icons',ASSETS/'textures/gui/sprites/wardrobe']:thumb.save(path/f'{key}.png')
    for j,(key,hexes) in enumerate(wing_styles):
        c=[tuple(bytes.fromhex(h)) for h in hexes]
        _,pair=paint(j+6,c)
        side=pair.crop((192,0,384,192))
        # Embroidered markings follow the carved edge and stay within the original silhouette.
        ink=ImageDraw.Draw(side)
        mask=side.getchannel('A')
        for k in range(5):
            mark(ink,41+k*16,68-k*4,2+(k%2),j,c)
        side.putalpha(mask)
        atlas=blank((384,192))
        for k in range(3):
            strip=ImageOps.mirror(side.crop((64*k,0,64*k+64,192)))
            for offset in (0,64):atlas.paste(strip,(128*k+offset,0))
        atlas.save(ASSETS/'textures/wear'/f'{key}.png')
        pair.paste(ImageOps.mirror(side));pair.paste(side,(192,0))
        save_icon(key,pair)
    for i,key in enumerate(['frost','petal','comet','wisp']):
        icon=blank((40,40));d=ImageDraw.Draw(icon)
        c=palette([5,4,6,2][i],0)
        for j in range(4):mark(d,5+j*9,32-j*7,2+j*.65,[0,3,1,2][i],c)
        save_icon(key,icon)
    for i,key in enumerate(['aurora','ember','corona','binary']):
        # Retain the original horn and crown profiles and add highlights to their baked materials.
        pal=[['332637','655163','94798b','bc9a8e','f2cfab'],
             ['35252b','58353c','914d54','c87a64','f6b788'],
             ['302837','594653','876f74','c0a373','f5d99c'],
             ['29283c','49405f','796488','ae85a7','f3c9d4']][i]
        atlas=Image.new('RGB',(128,256));pen=ImageDraw.Draw(atlas)
        for j,h in enumerate(pal,1):
            rgb=tuple(bytes.fromhex(h))
            for y in range(8):
                pen.line((0,j*8+y,127,j*8+y),fill=tuple(min(255,int(n*(1.12-y*.025))) for n in rgb))
        atlas.save(ASSETS/'textures/wear'/f'{key}.png')

def bake():
    refresh_originals()
    catalog=[]
    for g,(group,names) in enumerate(GROUPS.items()):
        names=names.split('|')
        assert len(names)==len(set(names))==20
        for i,name in enumerate(names):
            key=f'v{g}{i:02}';c=palette(i,g)
            if group=='Capes':atlas,icon=cape(i,c)
            elif group=='Wings':atlas,icon=wings(i,c)
            elif group=='Trails':
                atlas=None;icon=blank((32,32));d=ImageDraw.Draw(icon)
                for j in range(3+i//5):mark(d,4+j*4,25-j*3+(j%2)*2,2+j%3,i,c)
            else:
                atlas,icon,boxes=accessory(group,i,c)
                mesh=struct.pack('>BbH',1,0,len(boxes))+b''.join(struct.pack('>B6f',*b) for b in boxes)
                (ASSETS/'models/wear'/f'{key}.bin').write_bytes(mesh)
            if atlas:atlas.save(ASSETS/'textures/wear'/f'{key}.png')
            icon=icon.crop(icon.getbbox())
            icon.thumbnail((58,58),Image.Resampling.LANCZOS)
            thumb=blank((64,64));thumb.paste(icon,((64-icon.width)//2,(64-icon.height)//2))
            for path in [ROOT/'resources/wardrobe-icons',ASSETS/'textures/gui/sprites/wardrobe']:thumb.save(path/f'{key}.png')
            catalog.append(f'{key}\t{name}\t{group}\t{bytes(c[3]).hex()}\n')
    (ASSETS/'collection.tsv').write_text(''.join(catalog))
    path=ROOT/'resources/wardrobe.tsv'
    base=[s for s in path.read_text().splitlines() if s.split('\t')[0] not in {row.split('\t')[0] for row in catalog}]
    path.write_text('\n'.join(base)+'\n'+''.join(catalog))

if __name__=='__main__':bake()
