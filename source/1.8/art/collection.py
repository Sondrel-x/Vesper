"""Bake the Constellation collection. Runtime only loads meshes for equipped pieces."""
import atelier
import painted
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

def midnight_kitten():
    # UV front of the 5x4 vanilla cat head begins at (5,5).
    skin=Image.new("RGB",(64,32),(32,30,40))
    pen=ImageDraw.Draw(skin)
    pen.rectangle((5,5,9,8),fill=(37,34,45))
    for x in (5,8):
        pen.line((x,6,x+1,6),fill=(66,196,96))
        pen.point((x,6),fill=(123,222,125))
    pen.rectangle((2,26,4,27),fill=(52,45,54))
    pen.point((3,26),fill=(173,105,123))
    for x in (2,8):
        pen.point((x,12),fill=(115,80,96))
    return skin

def bake():
    midnight_kitten().save(ASSETS/"textures/wear/midnight_kitten.png")
    from familiars import ANIMALS, portrait
    (ASSETS/"animals.tsv").write_text("".join(f"v5{i:02}\t{path}\n" for i, (_, path, _) in enumerate(ANIMALS)))
    refresh_originals()
    Image.new("RGB",(1,1),"white").save(ASSETS/"textures/wear/solid.png")
    # The four original headpieces use the same cutout renderer as the expanded catalog.
    for key,i in [('aurora',0),('ember',6),('corona',3),('binary',18)]:
        atlas,icon,_=painted.make('Headwear',i,key,ASSETS)
        icon.thumbnail((58,58),Image.Resampling.LANCZOS)
        thumb=blank((64,64));thumb.paste(icon,((64-icon.width)//2,(64-icon.height)//2))
        for path in [ROOT/'resources/wardrobe-icons',ASSETS/'textures/gui/sprites/wardrobe']:thumb.save(path/f'{key}.png')
    catalog=[]
    for g,(group,names) in enumerate(GROUPS.items()):
        names=atelier.NAMES.get(group,names).split('|')
        assert len(names)==len(set(names))==20
        for i,name in enumerate(names):
            key=f'v{g}{i:02}';c=palette(i,g)
            if group=='Capes':atlas,icon=cape(i,c)
            elif group=='Wings':atlas,icon=wings(i,c)
            elif group=='Companions':atlas,icon=None,portrait(i)
            else:
                atlas,icon,c=painted.make(group,i,key,ASSETS)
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
