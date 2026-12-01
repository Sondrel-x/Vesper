"""Paint each wing as continuous feather or moth shapes on three joined UV panels."""
from PIL import Image, ImageDraw, ImageOps
import math

def curve(a,b,c,d,steps=20):
    return [tuple((1-t)**3*a[j]+3*(1-t)**2*t*b[j]+3*(1-t)*t*t*c[j]+t**3*d[j] for j in (0,1)) for t in (i/steps for i in range(steps+1))]

def paint(index,palette):
    wing=Image.new('RGBA',(192,192));pen=ImageDraw.Draw(wing)
    dark,shadow,middle,lit,glint=palette
    def plume(a,b,breadth):
        x,y=a;ex,ey=b;dx=ex-x;dy=ey-y;length=math.hypot(dx,dy)
        nx=-dy/length*breadth;ny=dx/length*breadth
        def pt(t,w):return (x+t*dx+w*nx,y+t*dy+w*ny)
        spine=curve(a,pt(.37,-.35),pt(.79,-.27),b)
        outer=curve(a,pt(.32,-1.1),pt(.77,-1.0),b)
        inner=curve(b,pt(.66,.72),pt(.20,.93),a)
        pen.polygon(outer+inner,fill=dark)
        pen.polygon(curve(pt(.035,0),pt(.34,-.92),pt(.76,-.78),pt(.945,-.06))+list(reversed(spine[1:-1])),fill=middle)
        pen.polygon(spine+curve(b,pt(.65,.50),pt(.25,.72),a),fill=shadow)
        pen.line(spine[2:16],fill=lit,width=1)
        for t in (.32,.49,.64):
            pen.line([pt(t,-.22),pt(t+.14,-.53)],fill=lit,width=1)
    if index!=8:
        flare={6:0,7:-12,9:8}[index]
        # Primaries sweep outward and end at staggered points. Shorter coverts overlap their roots.
        for j in reversed(range(8)):
            plume((10+j*10,78-j*6),(31+j*22,182-j*15+flare),15-j*.5)
        for j in reversed(range(8)):
            plume((6+j*10,72-j*6),(20+j*19,132-j*11+flare*.6),12)
        for j in reversed(range(7)):
            plume((2+j*11,71-j*6),(16+j*17,100-j*9),10)
        pen.line(curve((2,74),(30,46),(69,21),(97,32)),fill=lit,width=2)
        if index==7:
            for j in range(5):plume((24+j*10,57-j*6),(36+j*13,36-j*8),4)
        if index==9:
            for j in range(5):
                pen.line(curve((27+j*15,78-j*6),(32+j*15,80-j*6),(34+j*15,80-j*6),(37+j*15,78-j*6)),fill=glint,width=2)
    else:
        def lobe(a,b,c,d,e,f,g):return curve(a,b,c,d)+curve(d,e,f,g)+[a]
        for shape in (lobe((4,88),(39,45),(124,6),(187,7),(178,61),(139,108),(58,114)),
                      lobe((5,90),(56,80),(109,93),(143,123),(113,143),(63,137),(65,183))):
            pen.polygon(shape,fill=middle);pen.line(shape+[shape[0]],fill=dark,width=4)
        for target in [(181,13),(155,61),(116,92),(133,122),(68,169)]:
            pen.line(curve((7,90),(42,90),(target[0]*.77,target[1]),target),fill=shadow,width=3)
        for x,y,r in [(116,49,13),(91,118,8)]:
            for k,color in [(1,dark),(.76,lit),(.49,shadow),(.22,glint)]:
                h=int(r*k);pen.ellipse((x-h,y-h,x+h,y+h),fill=color)
    atlas=Image.new('RGBA',(384,192))
    for i in range(3):
        strip=wing.crop((64*i,0,64*(i+1),192))
        for offset in (0,64):atlas.paste(ImageOps.mirror(strip),(128*i+offset,0))
    pair=Image.new('RGBA',(384,192));pair.paste(ImageOps.mirror(wing),(0,0));pair.paste(wing,(192,0))
    return atlas,pair
