"""Paint seven original, vanilla-layout cape textures and matching wardrobe thumbnails."""
from pathlib import Path
from PIL import Image,ImageDraw,ImageFont,ImageOps
root=Path(__file__).resolve().parents[1]
assets=root/'hud/resources/assets/vesper/textures'
colors={
'Greed':('173831','40735d','d09d45','ffe69c'),
'Wrath':('401b2b','873044','ed6747','ffd797'),
'Envy':('103332','226258','6dc792','d5f5ae'),
'Pride':('302142','6c477b','cf9c55','ffe6ae'),
'Lust':('3e203b','7a355e','e989ac','ffe1d2'),
'Gluttony':('352622','704438','dd995e','ffe1a7'),
'Sloth':('20283d','41496a','96a5d3','e0d9ff')}
def paint(name,palette):
    bg,shadow,ink,shine=['#'+c for c in palette]
    im=Image.new('RGB',(40,64),bg);d=ImageDraw.Draw(im)
    def line(points,color=ink,width=1):d.line(points,fill=color,width=width)
    def poly(points,color=ink):d.polygon(points,fill=color)
    for x in (2,37):line([(x,3),(x,54)],shadow)
    for y in (4,50):line([(3,y),(9,y+6),(19,y+3),(30,y+6),(36,y)],ink)
    for x in (7,14,20,26,33):d.point((x,59-abs(20-x)//5),shine)
    if name=='Greed':
        for x,y in [(8,33),(15,37),(22,33)]:
            for off in (5,2,0):
                d.ellipse((x,y+off,x+10,y+off+4),fill=ink,outline=shadow);line([(x+2,y+off+1),(x+7,y+off+1)],shine)
        poly([(11,24),(15,18),(25,18),(29,24),(20,35)],ink)
        poly([(14,24),(18,20),(23,20),(26,24),(20,31)],shadow);line([(15,24),(25,24),(20,30),(18,23),(21,20)],shine)
    elif name=='Wrath':
        poly([(11,39),(10,30),(15,33),(16,22),(20,27),(26,16),(28,30),(31,29),(29,40),(21,45)],ink)
        poly([(16,39),(18,32),(21,36),(25,29),(24,39),(21,42)],shine)
    elif name=='Envy':
        line([(10,42),(18,43),(24,39),(24,36),(16,34),(13,30),(16,26),(25,24)],ink,3)
        poly([(19,22),(24,18),(30,21),(26,26),(20,25)],ink);d.point((26,21),bg);line([(28,23),(32,24),(33,22)],shine)
        for x,y in [(17,28),(15,31),(21,35),(23,38),(17,42)]:d.point((x,y),shine)
    elif name=='Pride':
        poly([(7,24),(14,29),(19,19),(25,29),(32,23),(28,37),(12,37)],ink)
        line([(12,38),(28,38)],shine);poly([(17,30),(20,27),(23,30),(20,34)],shadow)
        for x,y in [(7,23),(19,17),(32,22)]:d.ellipse((x-1,y-1,x+1,y+1),fill=shine)
    elif name=='Lust':
        line([(14,44),(20,38),(23,26)],ink,2);poly([(21,36),(29,31),(26,36)],shadow)
        poly([(9,23),(14,19),(19,20),(24,17),(30,22),(27,30),(20,34),(13,30)],ink)
        line([(12,24),(16,22),(23,22),(26,25),(22,29),(17,28),(17,25),(22,24)],shine)
    elif name=='Gluttony':
        poly([(8,21),(31,21),(28,31),(23,35),(21,36),(21,40),(27,43),(12,43),(18,40),(18,35),(13,32)],ink)
        d.ellipse((9,18,30,24),fill=shine);d.ellipse((12,19,27,22),fill=shadow);line([(13,25),(15,29),(19,32)],shine)
        for x,y in [(17,17),(21,14),(25,16)]:d.point((x,y),shine)
    else:
        d.ellipse((9,22,27,40),fill=ink);d.ellipse((15,19,30,35),fill=bg)
        for x,y in [(25,24),(30,18),(23,31)]:
            line([(x-2,y),(x+2,y)],shine);line([(x,y-2),(x,y+2)],shine)
    return im
if __name__=='__main__':
    for name,p in colors.items():
        face=paint(name,p);atlas=Image.new('RGB',(256,128),'#'+p[0]);atlas.paste(face,(4,4));atlas.paste(ImageOps.mirror(face),(48,4));id='sin_'+name.lower()
        atlas.save(assets/'wear'/(id+'.png'))
        thumb=Image.new('RGBA',(64,64));thumb.paste(face,(12,0))
        for path in [assets/'gui/sprites/wardrobe',root/'resources/wardrobe-icons']:thumb.save(path/(id+'.png'))
