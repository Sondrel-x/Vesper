"""Draw the 40 by 64 embroidered face, then lay it out on a Java cape atlas."""
from pathlib import Path
import math,random
from PIL import Image,ImageDraw,ImageOps
root=Path(__file__).resolve().parents[1]
assets=root/'hud/resources/assets/vesper/textures'
def paint(key):
    rng=random.Random(19)
    im=Image.new('RGB',(40,64));d=ImageDraw.Draw(im)
    base={'slwi_rose':(30,17,31),'nug_hoard':(11,35,29),'rtg_crossroads':(27,26,38),'sondrel_void':(15,10,38)}[key]
    for y in range(64):
        for x in range(40):
            shade=round(3*math.cos(x*.48)+2*math.sin(y*.12)+rng.uniform(-2,2))
            im.putpixel((x,y),tuple(v+shade for v in base))
    def poly(points,c):d.polygon(points,fill='#'+c)
    def line(points,c,w=1):d.line(points,fill='#'+c,width=w)
    def star(x,y,c):
        line([(x-1,y),(x+1,y)],c);line([(x,y-2),(x,y+2)],c)
    if key=='slwi_rose':
        # Velvet field, scalloped hem and an embroidered rose climbing a thorny stem.
        for x,k in [(2,1),(37,-1)]:
            line([(x+7*k,2),(x,8),(x,49),(x+4*k,54)],'896746')
            line([(x+2*k,10),(x+2*k,16)],'5d3444')
        line([(3,54),(13,59),(20,56),(27,59),(36,54)],'bf916b')
        line([(6,55),(13,57),(20,54),(27,57),(33,55)],'633849')
        line([(12,52),(17,46),(21,38),(20,29)],'63865d',2)
        poly([(18,44),(11,42),(7,36),(14,37),(18,40)],'385644')
        line([(10,38),(17,43)],'86a574')
        poly([(20,39),(23,33),(32,30),(29,36),(24,39)],'3d6553')
        line([(22,38),(29,33)],'96ae75')
        poly([(17,47),(20,44),(21,45)],'d89780')
        poly([(20,33),(16,31),(15,28),(19,29),(24,26),(27,26),(24,31)],'6d855b')
        poly([(7,21),(9,15),(14,14),(17,10),(23,9),(27,12),(31,13),(33,19),(30,24),(28,28),(22,31),(14,29),(10,26)],'6f2443')
        poly([(8,21),(11,16),(15,16),(17,20),(16,24),(19,28),(13,26)],'bd3657')
        poly([(13,15),(17,11),(22,10),(26,13),(21,13),(18,17)],'e57680')
        poly([(18,16),(22,13),(27,14),(30,18),(26,20),(22,19),(24,16)],'a52e52')
        poly([(19,17),(22,15),(25,16),(23,19),(20,20)],'ed8e90')
        poly([(16,20),(18,17),(20,21),(24,22),(28,20),(26,25),(20,27),(17,25)],'d64969')
        poly([(28,15),(31,16),(32,20),(29,24),(27,25),(29,21)],'ec6677')
        line([(9,20),(11,17),(14,16)],'f49f99')
        line([(17,23),(19,25),(22,25)],'fca5a2')
        line([(14,28),(21,30),(25,28)],'ba4c66')
        for x,y in [(8,9),(31,43),(7,47)]:star(x,y,'bf926e')
    elif key=='nug_hoard':
        for x,k in [(2,1),(37,-1)]:
            line([(x,58),(x,7),(x+5*k,3),(x+10*k,4)],'876032')
            for y in [13,49,55]:line([(x,y),(x+3*k,y-3),(x+3*k,y)],'cf974a')
        for x,y in [(11,46),(23,47),(17,50),(14,43),(19,41),(24,44)]:
            d.ellipse((x-4,y-1,x+4,y+2),fill='#8b532d');line([(x-3,y-1),(x+2,y-1)],'ffce65')
        # A gold dragon curling around a faceted emerald.
        body=[(30,39),(25,44),(15,44),(9,40),(7,34),(9,26),(15,22),(21,20),(24,16)]
        line(body,'623f28',7);line(body,'d59342',5);line([(8,34),(11,26),(16,23),(22,21)],'ffdd83',2)
        for x,y in [(7,33),(8,28),(11,24),(15,22)]:poly([(x,y),(x-3,y-5),(x+2,y-1)],'d9a452')
        poly([(19,20),(19,14),(16,9),(22,13),(24,10),(25,6),(27,12),(30,15),(29,17),(34,20),(31,23),(25,22),(22,25)],'dca854')
        line([(21,15),(25,13),(29,16)],'fff1ab');line([(27,17),(29,17)],'133c31')
        poly([(13,33),(17,28),(24,28),(28,33),(20,42)],'53bc83')
        poly([(13,33),(19,33),(20,41)],'257953');poly([(19,33),(24,28),(27,33)],'98f6b2');line([(14,32),(18,29),(22,29)],'d2ffe0')
        star(31,29,'ffffbd');star(10,13,'eecb76')
        line([(7,54),(20,60),(32,54)],'a47841');d.point((20,57),fill='#fff3a1')
    elif key=='rtg_crossroads':
        d.ellipse((5,8,33,37),outline='#544352')
        for x in (1,37):
            for y in (18,38,52):line([(x,y),(x,y-6),(x+1,y-8)],'574351')
        # Red plume over a segmented steel sallet.
        poly([(17,18),(17,12),(21,8),(27,7),(33,10),(36,17),(30,13),(31,17),(25,12),(21,13),(20,19)],'862c43')
        line([(18,15),(21,10),(27,8),(31,10)],'ff7664',2)
        poly([(10,23),(12,18),(17,15),(22,16),(27,20),(28,25),(25,29),(24,35),(19,39),(12,34),(11,28),(8,26)],'697386')
        poly([(12,22),(16,17),(20,17),(18,22)],'c7cbcf');poly([(20,24),(28,21),(27,26),(23,29),(22,34),(18,37)],'384051')
        line([(9,24),(16,24),(19,25),(27,22)],'151421',2);line([(11,23),(18,23),(20,24),(26,21)],'e7d8af')
        for x in [14,16,18]:line([(x,28),(x,31)],'343548')
        line([(5,40),(11,43),(19,47),(21,49)],'61434b',2)
        line([(35,38),(31,42),(23,46),(20,50),(18,56),(13,63)],'bb884f',3)
        line([(34,39),(30,42),(22,46),(19,52),(17,57),(13,62)],'f3ce83')
        star(32,34,'ffe8a9')
    else:
        # Near-black eclipse with a tilted accretion disc and a purple star field.
        for y in range(64):
            for x in range(40):
                dist=abs(x-(29-y*.39+4*math.sin(y/8)))
                if dist<9 and rng.random()<.45*(1-dist/10):
                    im.putpixel((x,y),rng.choice([(39,24,65),(56,29,84),(69,34,95)]))
        for _ in range(69):
            x,y=rng.randrange(1,39),rng.randrange(1,62)
            d.point((x,y),fill=rng.choice(['#927ccb','#b8a5e9','#594875']))
        d.ellipse((8,18,32,43),fill='#55368a');d.ellipse((9,19,31,42),fill='#ab72eb')
        d.ellipse((10,20,30,41),fill='#28183d');d.ellipse((11,21,29,40),fill='#0c0a19')
        poly([(1,42),(5,38),(14,34),(28,28),(37,24),(38,25),(34,29),(26,34),(14,39),(3,43)],'7650bc')
        line([(2,42),(12,37),(23,33),(32,28),(37,25)],'cd8dff',2)
        line([(10,38),(18,35),(25,32)],'ffdcff')
        for x,y in [(7,10),(30,8),(33,48),(16,55)]:star(x,y,'dcc1ff')
        line([(4,57),(11,53),(16,55),(26,49)],'58417e')
    return im
if __name__=='__main__':
    for key in ('slwi_rose','nug_hoard','rtg_crossroads','sondrel_void'):
        face=paint(key);atlas=Image.new('RGB',(256,128),face.getpixel((0,0)))
        atlas.paste(face,(4,4));atlas.paste(ImageOps.mirror(face),(48,4));atlas.save(assets/'wear'/(key+'.png'))
        icon=Image.new('RGBA',(64,64));icon.paste(face,(12,0))
        for dest in [assets/'gui/sprites/wardrobe',root/'resources/wardrobe-icons']:icon.save(dest/(key+'.png'))
