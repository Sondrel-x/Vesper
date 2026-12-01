"""Generate original indexed pixel artwork and the matching layered player geometry."""
from pathlib import Path
from PIL import Image,ImageDraw
import struct,math
from flight import paint
root=Path(__file__).resolve().parents[1]
assets=root/'hud/resources/assets/vesper'
ids=[s.split('\t')[0] for s in (root/'resources/wardrobe.tsv').read_text().splitlines()]
colors=[
('31243f','655073','a07fa0','d2b898','f3deac'),('182d38','30535a','588486','79afb0','d2e7cc'),
('372327','694439','997244','cda25b','ffe4a2'),('302633','563546','8c4859','c6787d','ecd1ad'),
('1b2237','37425d','526889','8e9fb8','cfcbd7'),('252c2c','3d5150','6a7770','aca588','e0ce9e'),
('202235','323448','4c4867','716986','b5a5bd'),('342330','5d303a','914442','cf714c','ffc781'),
('2f253f','4e3a65','80598b','b789ae','efcda9'),('192d40','304b67','486c86','80a4ae','d3ebe1'),
('2e2535','534352','786173','ae907e','e4cba2'),('30252f','50343e','80505c','ad7361','ebae84'),
('302938','514253','806c67','ae9772','e6c991'),('252637','44364a','705369','ab7a90','e6aea3')]
def draw(i):
    im=Image.new('P',(64,48));d=ImageDraw.Draw(im)
    def poly(points,c):d.polygon(points,fill=c)
    def line(points,c):d.line(points,fill=c)
    if i<6:
        lengths=[42,39,43,42,40,41]; h=lengths[i]
        poly([(20,2),(43,2),(46,14),(47,h-3),(43,h),(39,h-2),(35,h+1),(31,h-1),(25,h+2),(22,h),(17,h-1),(18,20)],1)
        poly([(21,3),(42,3),(44,13),(45,h-5),(39,h-4),(32,h-2),(22,h-2),(19,h-4),(20,18)],2)
        for x in (22,39):
            line([(x,6),(x+(-1 if x<32 else 1),19),(x+(-2 if x<32 else 2),h-5)],3)
        line([(20,6),(27,9),(36,9),(43,5)],4);line([(20,h-6),(26,h-4),(33,h-6),(39,h-5),(44,h-7)],4)
        for x in range(21,44,4): d.point((x,h-8+int(math.sin(x))),5)
        if i==0:
            d.ellipse((25,13,38,27),fill=4);d.ellipse((30,11,39,22),fill=2)
            line([(32,29),(32,34)],4); d.point((36,15),5)
        if i==1:
            poly([(21,23),(27,18),(32,17),(37,18),(42,23),(35,27),(28,27)],4)
            poly([(24,23),(31,19),(38,22),(32,26)],1);line([(32,20),(31,24)],5)
            for x in (26,32,38):line([(x,28),(x-1,31)],3)
        if i==2:
            poly([(31,11),(34,15),(33,17),(33,30),(31,34),(30,30),(30,17),(29,15)],4)
            line([(26,18),(31,20),(37,17)],5);line([(32,22),(32,28)],5)
        if i==3:
            line([(26,34),(30,30),(33,18)],4);poly([(31,29),(37,24),(34,29)],3)
            poly([(25,17),(29,14),(33,15),(36,13),(39,17),(36,23),(31,25),(26,22)],3)
            line([(27,18),(30,16),(35,17),(36,20),(32,22),(29,20),(32,18),(34,19)],5)
        if i==4:
            for x,y in [(25,24),(32,18),(38,24)]:
                poly([(x-2,30),(x-2,y),(x,y-5),(x+2,y),(x+2,30)],4);line([(x,y+1),(x,29)],1)
            line([(24,31),(39,31)],5)
        if i==5:
            poly([(23,14),(29,17),(34,16),(40,13),(38,21),(36,26),(31,31),(26,25)],4)
            poly([(23,15),(28,18),(26,20)],1);poly([(39,16),(35,19),(37,20)],1)
            line([(26,22),(29,23)],1);line([(36,21),(34,23)],1);line([(30,27),(32,27)],1)
    elif i<10:
        # One wing, mirrored in the atlas preview. Feather layers overlap from flight feathers to coverts.
        def feather(x,y,ex,ey,w,col):
            poly([(x,y),(x+w,y-1),(ex+2,ey-5),(ex,ey),(ex-2,ey-3),(x-2,y+3)],col)
            line([(x+1,y+2),(ex,ey-3)],min(5,col+1))
        if i==8:
            poly([(32,17),(39,10),(49,4),(60,1),(58,11),(54,18),(46,23),(56,25),(53,32),(46,35),(44,43),(39,37),(40,29),(33,22)],1)
            poly([(35,17),(48,7),(57,4),(53,14),(45,20),(37,22)],3)
            poly([(37,24),(50,26),(48,31),(44,33),(41,37)],3)
            for ex,ey in [(56,5),(53,13),(47,18),(48,28),(43,33)]:line([(36,22),(ex,ey)],2)
            d.ellipse((46,9,52,15),fill=4);d.ellipse((48,10,51,13),fill=1);d.point((49,11),5)
        else:
            rise={6:4,7:0,9:8}[i]
            poly([(32,20),(39,10+rise),(49,3+rise),(60,rise),(57,10+rise),(49,20),(35,29)],1)
            for j in range(7):
                x=55-j*3;y=5+rise+j
                feather(x,y, min(63,62-j*4),18+rise+j*3+(j%2)*2,3,2+(j%2))
            for j in range(6):feather(53-j*3,7+rise+j,57-j*4,18+rise+j*2,2,3)
            line([(33,21),(40,12+rise),(49,6+rise),(58,2+rise)],4)
            if i==7:
                for x,y in [(50,9),(44,13),(39,17)]:line([(x,y),(x+2,y-6),(x+1,y-2)],5)
            if i==9:line([(39,19),(47,14),(53,11)],5)
        im.paste(im.crop((32,0,64,48)).transpose(Image.Transpose.FLIP_LEFT_RIGHT),(0,0))
    else:
        if i==10:
            poly([(33,27),(39,22),(48,17),(50,11),(48,7),(43,5),(38,8),(40,12),(43,11),(42,9),(45,8),(47,11),(45,15),(37,19),(32,22)],2)
            line([(34,23),(44,17),(48,13),(48,9),(45,6),(42,6)],4)
            for x,y in [(36,21),(40,19),(44,17),(47,15),(48,11)]:line([(x,y),(x+2,y+2)],3)
        if i==11:
            poly([(34,26),(36,19),(42,14),(43,8),(48,2),(46,11),(47,15),(42,21),(39,27)],2)
            line([(36,23),(39,19),(44,15),(45,10),(47,5)],4);line([(39,22),(42,21)],5)
        if i==12:
            poly([(31,24),(49,22),(50,18),(45,20),(46,12),(41,18),(38,16),(37,8),(34,17),(31,12)],3)
            line([(32,20),(39,21),(48,19)],5);d.rectangle((32,16,34,19),4)
        if i==13:
            poly([(33,23),(38,13),(48,5),(47,19),(44,25)],1)
            poly([(36,21),(40,14),(46,9),(44,21),(41,23)],3)
            line([(40,20),(45,12),(43,20)],5)
        im.paste(im.crop((32,0,64,48)).transpose(Image.Transpose.FLIP_LEFT_RIGHT),(0,0))
    return im
for i,id in enumerate(ids[:14]):
    raw=draw(i);palette=['000000']+list(colors[i]);rgb=[tuple(bytes.fromhex(c)) for c in palette]
    icon=Image.new('RGBA',raw.size);icon.putdata([(*rgb[v],255 if v else 0) for v in raw.getdata()])
    # Standard 64x32 cape layout at 4x resolution. Both cloth faces carry the embroidery.
    if i<6:
        face=icon.crop(raw.getbbox()).resize((40,64),Image.Resampling.NEAREST)
        cloth=Image.new('RGBA',(40,64),rgb[1]+(255,));cloth.alpha_composite(face)
        atlas=Image.new('RGBA',(256,128),rgb[1]+(255,))
        atlas.paste(cloth,(4,4));atlas.paste(cloth.transpose(Image.Transpose.FLIP_LEFT_RIGHT),(48,4))
        atlas.save(assets/'textures/wear'/(id+'.png'))
        icon=cloth.copy()
    elif i<10:
        atlas,icon=paint(i,rgb[1:])
        atlas.save(assets/'textures/wear'/(id+'.png'))
    icon.thumbnail((60,44));thumb=Image.new('RGBA',(64,64));thumb.alpha_composite(icon,((64-icon.width)//2,(64-icon.height)//2))
    for path in [root/'resources/wardrobe-icons',assets/'textures/gui/sprites/wardrobe']:thumb.save(path/(id+'.png'))
    if i<10:
        (assets/'models/wear'/(id+'.bin')).unlink(missing_ok=True)
        continue
    atlas=Image.new('RGB',(128,256))
    for n,color in enumerate(rgb):ImageDraw.Draw(atlas).rectangle((0,n*8,127,n*8+7),fill=color)
    atlas.save(assets/'textures/wear'/(id+'.png'))
    groups=[]
    for side in ([-1,1] if 6<=i<10 else [0]):
        boxes=[];scale=.46 if i<6 else .58 if i<10 else .42
        for y in range(raw.height):
            x=0
            while x<64:
                v=raw.getpixel((x,y));start=x;x+=1
                while x<64 and x!=32 and raw.getpixel((x,y))==v:x+=1
                if not v or side<0 and start>=32 or side>0 and start<32:continue
                if i<6: z=4.25+y*.054+math.cos((start+x)*.22)*.16; top=-.6; thickness=.65
                elif i<10:z=6.8+abs((x+start)/2-32)*.085;top=-10;thickness=1.15
                else:
                    top=-17; z=-3.5 if i==12 else -1.4+abs((x+start)/2-32)*.065
                    thickness=3.1 if i in (10,11) else 1.75
                boxes.append((v,(start-32)*scale,y*scale+top,z,(x-start)*scale,scale+.002,thickness))
        groups.append((side,boxes))
    p=assets/'models/wear';p.mkdir(parents=True,exist_ok=True)
    with (p/(id+'.bin')).open('wb') as f:
        f.write(bytes([len(groups)]))
        for side,boxes in groups:
            f.write(struct.pack('>bH',side,len(boxes)))
            for box in boxes:f.write(struct.pack('>B6f',*box))
