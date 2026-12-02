"""Original cutout textures for the wearable layers. Pixel coordinates use a 128px tile."""
import math
from PIL import Image, ImageDraw, ImageOps
from atelier import colors, trail

def curve(a,b,c,d):
    return [tuple((1-t)**3*a[j]+3*(1-t)**2*t*b[j]+3*(1-t)*t*t*c[j]+t**3*d[j] for j in (0,1)) for t in (n/24 for n in range(25))]

def head(i,c):
    im=Image.new('RGBA',(128,80));d=ImageDraw.Draw(im);kind=i%4;stage=i//4
    def leaf(a,b,m,w,col):
        pts=curve(a,(m[0]-w,m[1]),(b[0]-w,b[1]+8),b)+curve(b,(b[0]+w,b[1]+11),(m[0]+w,m[1]),a)
        d.polygon(pts,fill=c[col],outline=c[0]);d.line(curve(a,m,(b[0],b[1]+8),b)[3:-3],fill=c[3],width=1)
    if kind==0:
        def tine(points,width):
            for j in range(1,len(points)):d.line([points[j-1],points[j]],fill=c[2],width=max(1,round(width*(1-j/len(points))+.6)))
            d.line([(x-1,y) for x,y in points[:15]],fill=c[3],width=1)
        tine(curve((34,76),(26,54),(5,41),(12+stage*2,6)),9)
        for j in range(2+stage%3):
            y=54-j*9;x=18-j*2
            tine(curve((x+5,y+5),(x-4,y),(x-9,y-8),(x-9+j,y-17)),5)
        for j in range(3):d.line((27-j*3,65-j*4,32-j*3,61-j*4),fill=c[4],width=2)
    elif kind==2:
        end=(9+stage,5 if stage==3 else 15+stage)
        leaf((35,75),end,(19,43),9,2);leaf((31,64),(end[0]+2,end[1]+11),(22,42),3,3)
        for j in range(3):leaf((33,69-j*2),(12-j*2,64-j*4),(22,62-j*3),2,1)
    else:
        arc=curve((64,68),(45,60),(27,73),(8,55))
        d.line(arc,fill=c[0],width=6);d.line(arc,fill=c[3],width=3)
        for j in range(4+stage%2):
            x=14+j*10;y=58+int(6*math.sin(j*.8))
            leaf((x+4,y),(x-4,y-10-(j%3)*3-stage),(x-1,y-4),2+kind*.6,2)
        d.ellipse((57,55,71,69),fill=c[1],outline=c[3],width=2)
        d.polygon([(64,55),(67,62),(64,66),(61,62)],fill=c[4])
    half=im.crop((0,0,64,80));im.paste(ImageOps.mirror(half),(64,0))
    return im

def ring(i,c):
    im=Image.new('RGBA',(128,128));d=ImageDraw.Draw(im);n=6+i%5
    for r,w,col in [(47,3,1),(47,1,4),(42,1,2)]:
        for j in range(n):
            a=j*360/n;d.arc((64-r,64-r,64+r,64+r),a+1+i%4,a+360/n-1-i%4,fill=c[col],width=w)
    for j in range(n):
        a=j*math.tau/n
        def pt(r,side=0):return (64+r*math.cos(a)-side*math.sin(a),64+r*math.sin(a)+side*math.cos(a))
        length=9+(j%2)*3+i//5
        if i%4==0:
            d.polygon([pt(40),pt(46,3),pt(46+length),pt(46,-3)],fill=c[2],outline=c[4])
        elif i%4==1:
            d.polygon(curve(pt(43),pt(42,8),pt(50,8),pt(48+length,4))+[pt(48,1)],fill=c[3])
        elif i%4==2:
            x,y=pt(49);d.ellipse((x-3,y-3,x+3,y+3),fill=c[2],outline=c[4])
        else:d.line([pt(42,-5),pt(48+length),pt(42,5)],fill=c[3],width=2)
        if i//5%2:d.line([pt(37,-2),pt(39),pt(37,2)],fill=c[3])
    return im

def familiar(i,c):
    im=Image.new('RGBA',(96,96));d=ImageDraw.Draw(im)
    def oval(box,col,edge=None):d.ellipse(box,fill=c[col],outline=c[edge] if edge is not None else None)
    def blade(a,b,k,l,col):
        d.polygon(curve(a,k,l,b)+curve(b,(l[0]+7,l[1]+4),(k[0]+5,k[1]+7),a),fill=c[col],outline=c[0])
    def eye(x,y):
        oval((x-3,y-3,x+3,y+4),0);d.point((x-1,y-2),fill=c[4])
    if i in (5,7,8,18):
        for side in (-1,1):
            def p(x,y):return (48+side*x,y)
            if i==5:
                for shape in [(p(1,48),p(43,13),p(12,25),p(29,10)),(p(1,49),p(31,76),p(29,43),p(39,54))]:
                    a,b,k,l=shape;d.polygon(curve(a,k,l,b)+curve(b,p(38,49),p(13,62),a),fill=c[2],outline=c[0])
                x,y=p(25,32);oval((x-6,y-6,x+6,y+6),3,0);oval((x-3,y-3,x+3,y+3),1)
            elif i==18:
                x,y=p(9,49);oval((x-9,28,x+9,66),2,0)
                for j in range(3):d.line([p(12,37+j*9),p(24,31+j*12),p(29,27+j*13)],fill=c[3],width=2)
            else:
                edge=curve(p(1,50),p(15,27),p(37,30),p(45,16 if i==8 else 41))
                back=[p(32,42),p(31,49),p(21,45),p(17,55),p(10,52),p(3,62)] if i==8 else curve(p(45,41),p(32,38),p(17,66),p(1,55))
                d.polygon(edge+back,fill=c[2],outline=c[0])
                d.line([p(2,49),p(19,39),p(40,24 if i==8 else 41)],fill=c[3],width=2)
        oval((44,37,52,62),1,0)
        if i==7:d.line(curve((48,59),(50,75),(66,77),(61,88)),fill=c[2],width=2)
    elif i in (4,9,14,19):
        if i in (4,14):
            d.arc((37,11,59,40),175,365,fill=c[3],width=3)
            d.polygon([(49,22),(70,36),(62,67),(48,78),(33,66),(26,36)],fill=c[1],outline=c[3])
            for x in (34,48,62):blade((x,64),(x,37),(x-7,54),(x+1,42),3)
            for y in (35,65):d.line((29,y,66,y),fill=c[4],width=2)
        else:
            for j in range(4):blade((40+j*4,74),(28+j*12,16+(j%2)*8),(21+j*5,58),(47+j*3,38),1+j%3)
            oval((37,44,58,65),3);oval((43,49,53,60),4)
    elif i in (2,6,12,17):
        pts=curve((17,73),(72,83),(67,53),(45,55))+curve((45,55),(17,55),(41,25),(56,35))
        for j in range(1,len(pts)):d.line([pts[j-1],pts[j]],fill=c[2],width=1+int(10*j/len(pts)))
        for j in range(8,40,5):
            x,y=pts[j];d.polygon([(x-3,y),(x+1,y-7),(x+4,y+1)],fill=c[3])
        oval((46,29,66,43),2,0);blade((48,34),(45,17),(45,31),(44,22),3);eye(59,34)
        if i==12:blade((44,50),(22,25),(40,31),(28,31),3)
    else:
        bird=i in (0,10,15);hare=i in (3,13)
        if not bird and not hare:
            blade((40,72),(11,42),(18,82),(7,61),2);blade((18,62),(11,42),(10,58),(10,47),4)
        oval((31,44,65,77),2,0);oval((37,47,57,70),3)
        oval((28,26,65,54),2,0)
        for x,s in [(32,-1),(60,1)]:
            if not bird:blade((x,35),(x+s*(6 if hare else 11),4 if hare else 18),(x-5,26),(x+s*5-3,11),2)
            elif i!=15:
                oval((x-1,34,x+10,45),3);blade((x+6,33),(x+s*7,24),(x,29),(x+1,27),1)
        eye(40,38);eye(55,38)
        if bird:
            d.polygon([(44,42),(53,42),(48,50)],fill=c[3] if i==15 else c[1])
            for j in range(4):blade((58+j,48+j),(52+j*3,73+j%2),(66+j,52),(60+j,65),1+j%2)
        else:
            d.polygon([(33,43),(47,47),(62,43),(51,53),(44,53)],fill=c[4])
            d.polygon([(43,45),(52,45),(48,49)],fill=c[0])
        for x in (35,52):oval((x,72,x+9,77),1)
    return im

def make(group,i,key,assets):
    c=colors(i)
    if group=='Trails':return None,trail(i,c),c
    icon={'Headwear':head,'Halos':ring,'Companions':familiar}[group](i,c)
    # The flat ModelPart unwraps its front and back onto adjacent rectangles.
    tile=Image.new('RGBA',(128,128));im=icon.copy();im.thumbnail((128,128))
    tile.paste(im,((128-im.width)//2,(128-im.height)//2))
    atlas=Image.new('RGBA',(256,128));atlas.paste(tile);atlas.paste(ImageOps.mirror(tile),(128,0))
    if group=='Headwear':
        for j in range(4):
            strip=tile.crop((j*32,0,(j+1)*32,128))
            atlas.paste(strip,(64*j,0));atlas.paste(strip,(64*j+32,0))
    return atlas,icon,c
