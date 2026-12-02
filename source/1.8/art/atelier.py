"""Sculpted wardrobe pieces; lengths are in Minecraft model pixels, Y points down."""
import math
import struct
from PIL import Image, ImageDraw, ImageColor, ImageOps

NAMES={
 'Headwear':'Widow Antlers|Thorn Diadem|Temple Jackal|Crescent Tiara|Rose Trellis|Polar Spires|Ember Oni|Tide Fins|Royal Hart|Garnet Comb|Dusk Lynx|Solar Laurel|Broken Tines|Jade Pagoda|Frost Hare|Veiled Duchess|Copper Ibex|Pearl Fan|Onyx Kitsune|Star Sovereign',
 'Halos':'Astral Compass|Cinder Fracture|Glass Rosary|Solar Dial|Moon Cradle|Thorn Covenant|Glacier Needles|Jade Orrery|Dusk Eclipse|Amber Lanterns|Violet Hour|Copper Sundial|Lotus Shrine|Tidal Current|Golden Astrolabe|Witch Spindle|Blood Crescent|Opal Tiara|Snowflake Seal|Void Meridian',
 'Companions':'Dusk Owl|Amber Fox|Jade Wyrm|Snow Hare|Rose Lantern|Frost Moth|Cinder Newt|Tide Ray|Velvet Bat|Astral Familiar|Barn Owl|Pearl Fennec|Copper Wyvern|Briar Jackalope|Witch Lantern|Night Raven|Silver Wolf|Amethyst Serpent|Dune Scarab|Ember Sprite',
 'Trails':'Fireflies|Rune Sparks|Moon Dust|Petal Drift|Cold Stars|Golden Needles|Eclipse Dust|Lotus Wake|Starlings|Frost Shards|Halo Wake|Briar Bloom|Amber Stars|Tide Runes|Silver Bubbles|Ash Blossom|Violet Flare|Garnet Rain|Jade Rings|Dawn Petals'
}
# Materials pair a deep silhouette with a contrasting enamel, metal and glint.
SWATCHES=[
 '201e32 48334b 916174 d9aa81 fff1c9','231c21 583143 b74349 e79b68 ffd995',
 '132b32 214749 448574 96cba5 f3dfab','2c2432 535064 9293ab d5bec7 fff2d0',
 '271f32 4b384d 8b445f db7b89 f4c7ad','1c293c 304c66 6193ab a5d6d9 eef8ef',
 '2b1d32 49374d 9f514d e38a55 ffd49a','16283a 284357 447f89 8bbeb7 d9deb7',
 '251f32 423449 755267 b69282 f3d5a9','301e32 553043 994b67 de8b91 f9dfa9',
 '212231 354457 746995 b9a2c3 f5dfce','30232b 605045 a7884d e9bd69 f8e8aa',
 '1d252e 394945 64745b b0a674 e6dbab','122b2e 24544f 488b70 a6c191 f0dca5',
 '212b3c 405472 7794ae c3d2d7 f8ead6','272138 483455 7a517b c49ba8 f5dab2',
 '29222d 51434d 986955 d19c6f f4dcac','1d2839 385065 667f90 b6b4c2 f5e9dd',
 '201f2e 40374e 73536f b48eaa eccee0','202139 41365b 775594 bc8ed3 f6dba8']
def colors(i):return [ImageColor.getrgb('#'+h) for h in SWATCHES[i].split()]

class Sculpture:
    def __init__(self):self.parts=[]
    def box(self,p,x,y,z,w,h,d,rx=0,ry=0,rz=0):
        self.parts.append((p,x,y,z,w,h,d,rx,ry,rz))
    def rod(self,p,a,b,w,depth=None):
        x,y,z=[v-u for u,v in zip(a,b)]
        self.box(p,*[(u+v)/2 for u,v in zip(a,b)],w,math.hypot(x,y,z)+.08,depth or w,
                 math.atan2(z,math.hypot(x,y)),0,math.atan2(-x,y))
    def chain(self,pts,widths,shades):
        for a,b,w,c in zip(pts,pts[1:],widths,shades):self.rod(c,a,b,w)
    def gem(self,x,y,z,s,p=3):
        self.box(p,x,y,z,s,s,s*.65,0,0,.785)
        self.box(4,x-.13*s,y-.14*s,z-.32*s,s*.24,s*.34,s*.12,0,0,.785)
    def write(self,path):
        data=struct.pack('>BBH',0,1,len(self.parts))
        path.write_bytes(data+b''.join(struct.pack('>B9f',*part) for part in self.parts))
    def icon(self,c):
        faces=[]
        for shade,x,y,z,w,h,d,rx,ry,rz in self.parts:
            pts=[]
            for a,b,e in [(a,b,e) for a in (-w/2,w/2) for b in (-h/2,h/2) for e in (-d/2,d/2)]:
                b,e=b*math.cos(rx)-e*math.sin(rx),b*math.sin(rx)+e*math.cos(rx)
                a,e=a*math.cos(ry)+e*math.sin(ry),-a*math.sin(ry)+e*math.cos(ry)
                a,b=a*math.cos(rz)-b*math.sin(rz),a*math.sin(rz)+b*math.cos(rz)
                a,b,e=a+x,b+y,e+z
                pts.append((a*.94-e*.34,b*.97+e*.24+a*.08,e*.91+a*.33-b*.24))
            for ids,f in [((0,4,6,2),1),((1,3,7,5),.77),((0,2,3,1),.77),((4,5,7,6),.88),((0,1,5,4),1.13),((2,6,7,3),.65)]:
                vs=[pts[j] for j in ids]
                faces.append((sum(v[2] for v in vs)/4,vs,tuple(min(255,round(k*f)) for k in c[shade])))
        xs=[v[0] for _,vs,_ in faces for v in vs];ys=[v[1] for _,vs,_ in faces for v in vs]
        zoom=200/max(max(xs)-min(xs),max(ys)-min(ys))
        im=Image.new('RGBA',(208,208));d=ImageDraw.Draw(im)
        for _,vs,col in sorted(faces,key=lambda face:-face[0]):
            d.polygon([(4+(x-min(xs))*zoom,4+(y-min(ys))*zoom) for x,y,_ in vs],fill=col)
        return im.crop(im.getbbox())

def head(i):
    m=Sculpture();kind=i%4;stage=i//4
    for s in (-1,1):
        def pt(x,y,z):return (s*x,y,z)
        if kind==0:
            sweep=[.8,1.3,1.6,.55,1.1][stage]
            pts=[pt(3.9,-7.8,-.4),pt(5.4,-9,.2),pt(5.4+sweep,-10.5,1.2),pt(5.1+sweep,-12.5,1.9),pt(4.6+sweep,-14,1.3)]
            m.chain(pts,[1.45,1.15,.83,.4],[1,2,2,3])
            for j in range(1,2+stage%3):
                a=pts[j];m.chain([a,(a[0]+s*1.0,a[1]-.65,a[2]-.6),(a[0]+s*1.4,a[1]-1.9,a[2]-1)], [.67,.34],[2,3])
            m.box(3,*pts[1],1.48,.36,1.22)
        elif kind==2:
            tall=[3.4,2.8,2.6,4.7,3.3][stage];lean=[.95,.3,1.6,.45,1.2][stage]
            m.chain([pt(3,-7.7,0),pt(3.8,-8.7,0),pt(4+lean,-9.1-tall,.65)], [2.0,1.2],[1,2])
            m.rod(3,pt(3.6,-8.7,-.66),pt(4+lean,-8.9-tall,-.1),.40)
            m.rod(2,pt(4,-8,.3),pt(5.6,-8.8,1),.62)
            if stage in (1,4):m.gem(*pt(4.5,-7.8,-.7),.63)
        else:
            m.chain([pt(.05,-8.3,-4.5),pt(2.5,-8.55,-4.25),pt(4.45,-8.1,-2),pt(4.5,-7.9,1.4)], [.45,.48,.44],[3,2,2])
            for j in range(2+stage%3):
                x=1.1+j*.9;y=-8.55;z=-4.6+j*.4
                end=pt(x+.6,y-1.35-(1-j*.16)*(1+stage*.19),z+.3)
                m.rod(2,pt(x,y,z),end,.52 if kind==1 else .80,.32)
                m.gem(*end,.48,3)
            if stage in (1,3,4):
                m.rod(3,pt(4.5,-8,-2),pt(4.65,-5.6,-2),.15)
                m.gem(*pt(4.65,-5.4,-2),.56)
    if kind%2:m.gem(0,-8.8,-4.65,1.45)
    return m

def halo(i):
    m=Sculpture();kind=i%5;stage=i//5
    n=[12,14,12,16,14][kind]
    def pos(a,r=5.65):
        return (r*math.cos(a),-12.9+math.sin(a)*[.55,1.25,-.8,.9][stage]+math.sin(a*2)*(.7 if kind==3 else 0),r*math.sin(a))
    for j in range(n):
        a=j*math.tau/n;b=(j+1)*math.tau/n
        if kind==1 and j%4==0:continue
        if kind==4 and (j==0 or j==n-1):continue
        m.rod(2 if j%3 else 3,pos(a),pos(b),.32 if kind!=2 else .21)
        x,y,z=pos(a)
        if i in (3,6,10,15,18) and j%2==0:
            tip=(x*1.12,y-1.4-(j%3)*.3,z*1.12)
            m.chain([pos(a),tip,pos(b)], [.35,.24],[3,2])
        if i in (4,8,12,16) and j<n//2:
            base=(x*.85,y+1.6*math.sin(a),z*.85)
            m.rod(2,base,(pos(b)[0]*.85,pos(b)[1]+1.6*math.sin(b),pos(b)[2]*.85),.35)
        if i in (7,14,19) and j%2==0:
            def orbit(t):return (4.25*math.cos(t),-13.2+2*math.sin(t),4.25*math.sin(t))
            m.rod(3,orbit(a),orbit(b),.29)
        if kind==2 and j%2==0:m.gem(x,y,z,.8+.1*stage)
        if kind in (0,3) and j%(n//4)==0:
            m.rod(3,pos(a,5.1),pos(a,7.0),.33)
            m.gem(*pos(a,6.6),.84,2)
        if kind==1 and j%3==1:
            m.chain([pos(a,5.6),(x*1.09,y-.9,z*1.09),(x*1.15,y-1.7,z*1.15)],[.55,.28],[2,3])
        if kind==4 and j%3==0:
            m.rod(3,pos(a),(x,y+1.1,z),.17);m.gem(x,y+1.4,z,.62)
        if stage==2 and j%2==0:m.rod(3,pos(a,4.55),pos(b,4.55),.18)
        if stage==3 and j%3==0:m.gem(*pos(a,4.55),.5)
    return m

def pet(i):
    m=Sculpture()
    def body(x,y,z,w,h,d,p=2,tilt=0):m.box(p,6.5+x,y-1.2,z,w,h,d,tilt)
    def point(x,y,z):return (6.5+x,y-1.2,z)
    def line(p,a,b,w):m.rod(p,point(*a),point(*b),w)
    owl=i in (0,10,15);fox=i in (1,11,16);dragon=i in (2,6,12,17)
    rabbit=i in (3,13);flying=i in (5,7,8,18);spirit=i in (4,9,14,19)
    if spirit:
        if i in (4,14):
            body(0,-2.4,0,1.8,2,1.4,3);body(0,-1.25,0,2.3,.4,1.8,1)
            body(0,-3.55,0,2.5,.5,2,2);body(0,-4,0,1.5,.42,1.3,3)
            for s in (-1,1):
                for t in (-1,1):body(.86*s,-2.4,.7*t,.19,2,.18,1)
                line(2,(s*.55,-4,0),(0,-4.8,0),.22)
            m.gem(*point(0,-.75,0),.6)
        else:
            m.gem(*point(0,-2.8,0),1.75,2)
            for s in (-1,1):
                line(2,(s*.7,-2.5,0),(s*1.65,-3.6,.1),.40)
                line(3,(s*1.65,-3.6,.1),(s*1.45,-4.4,.2),.25)
            line(3,(0,-3.2,0),(.35,-4.85,.25),.47)
            m.gem(*point(.15,-1.1,0),.6)
        return m
    if flying:
        body(0,-2.65,0,1.05,1.15,2.6,1)
        for s in (-1,1):
            if i==5:  # A silk moth with tall forewings and shorter, eye-spotted hindwings.
                for x,y,z,w,h,d in [(1.35,-3.45,-.35,1.45,2.4,.55),(2.1,-4.25,-.4,1.1,1.45,.5),(1.3,-2.3,1,1.7,1.45,.58)]:
                    m.box(2,6.5+s*x,y-1.2,z,w,h,d,.12,s*.25,s*.55)
                m.gem(*point(s*1.85,-3.6,-.82),.64)
            elif i==7:
                for j in range(4):
                    m.box(2 if j%2 else 3,6.5+s*(.8+j*.5),-3.8+j*.12,.12+j*.12,.86,.4,2.6-j*.53,0,-s*.18,s*.1)
                body(s*.43,-2.9,-.75,.32,.25,.34,4)
            elif i==8:
                for j in range(3):
                    line(1,(s*.6,-2.45,0),(s*(1.6+j*.43),-3.15-j*.26,j*.48),.40)
                    m.box(2,6.5+s*(1.2+j*.44),-4.05,.24+j*.36,.84,1.3-j*.12,.32,0,s*.28,s*.56)
                line(2,(s*.32,-3,-1),(s*.6,-3.85,-.8),.4)
            else:
                body(s*.49,-3.25,.16,.91,.72,2.5,2)
                for j in range(3):line(3,(s*.65,-2.6,-.7+j*.8),(s*1.43,-2.4,-.97+j*.95),.19)
            line(3,(s*.2,-3,-1),(s*.8,-3.65,-1.55),.16)
        if i in (7,8):line(2,(0,-2.65,.9),(0,-2.45,3.1),.28)
        return m
    body(0,-1.2,.45,2.0,2.2,2.5,1,-.12)
    body(0,-1.45,-.45,1.4,1.48,1.1,3)
    body(0,-3.0,-.55,2.45,1.8,2.15,2)
    for s in (-1,1):
        body(s*.69,-3.25,-1.63,.54,.57,.2,0)
        body(s*.69-.09,-3.38,-1.77,.18,.19,.1,4)
        body(s*.64,-.1,-.45,.68,.39,1.05,3)
        if owl:
            line(2,(s*.85,-2.1,0),(s*1.32,-.5,.85),.75)
            line(1,(s*.75,-3.65,-.25),(s*1.3,-4.25,.1),.47)
        elif fox or rabbit:
            height=2.5 if rabbit or i==11 else 1.35
            line(1,(s*.62,-3.7,-.4),(s*1.22,-3.7-height,.05),.72)
            line(3,(s*.65,-3.87,-.82),(s*1.20,-3.64-height,-.38),.31)
            if i==13:line(2,(s*1,-4.2,.2),(s*1.9,-5,.7),.4)
        else:
            line(3,(s*.76,-3.5,0),(s*1.34,-4.45,.8),.42)
            if i in (2,12):line(2,(s*.85,-1.6,.4),(s*2.3,-2.7,1.4),.77)
    for s in (-1,1):
        if owl:
            body(s*.69,-3.14,-1.65,.95,.87,.26,3)
            body(s*.68,-3.21,-1.85,.42,.53,.18,0)
            body(s*.70,-3.35,-1.98,.15,.19,.09,4)
            line(1,(s*.22,-3.62,-1.77),(s*1.18,-3.9,-1.48),.28)
            for j in range(3):
                line(2+j%2,(s*(.24+j*.23),-2.03+j*.13,-.97),(s*(.32+j*.22),-1.65+j*.13,-1.01),.19)
        elif fox or rabbit:
            line(3,(s*.37,-2.83,-1.77),(s*1.22,-2.98,-1.55),.42)
            line(1,(s*.37,-3.58,-1.65),(s*.96,-3.63,-1.58),.24)
            if fox:line(3,(s*1.03,-2.81,-1.13),(s*1.42,-2.58,-.74),.42)
        else:
            for j in range(3):m.gem(*point(s*(.5+j*.17),-3.85+j*.12,-.6+j*.4),.28,3)
    if owl:body(0,-2.96,-1.85,.54,.56,.72,3)
    else:body(0,-2.67,-1.67,1.15,.73,1.25,3);body(0,-2.65,-2.32,.66,.38,.27,0)
    if rabbit:body(0,-1,1.85,.9,1,1,4)
    elif not owl:
        m.chain([point(0,-1,1.25),point(.55,-1.45,2.3),point(1.45,-2.25,2.6),point(1.8,-2.85,2.3)],[.96,.76,.52],[1,2,3])
    return m

# One distinct particle glyph per trail, shown at each world-space trail sample.
GLYPHS=[
 ['..+..','.*#*.','+#@#+','.*#*.','..+..'], ['..###','.#..#','##.#.','.#...','.##..'],
 ['..###.','.##...','##....','##....','.##..#','..###.'], ['...##','..#@#','.###.','.##..','#....'],
 ['#..#..#','.##.##.','..#.#..','###@###','..#.#..','.##.##.','#..#..#'],
 ['.....#','....##','...##.','..##..','.##...','#.....'], ['..###.','.#...#','##....','##...#','.####.'],
 ['#..#..#','##.#.##','.#####.','..#@#..','...#...'], ['#.....#','##...##','.##.##.','..###..','...#...'],
 ['...#..','..#@#.','.#@##.','..##..','..#...'], ['.####.','#....#','.#..#.','..##..'],
 ['..##...','.####..','##@###.','.###..#','..#.##.','..##...'], ['...#...','.#####.','..#@#..','.##.##.'],
 ['....##.','...#..#','..#....','.#..##.','#..#..#'], ['.##....','#..#...','.##.##.','...#..#','....##.'],
 ['..#.#..','.##.##.','###@###','..###..','..#.#..'], ['....#..','...##..','.##@###','..##...','..#....'],
 ['...#...','..##...','.###...','.##..#.','....##.'], ['.###...','#...#..','.###.#.','...#..#','....##.'],
 ['##...##','#@#.#@#','.#####.','..###..','...#...']]
def trail(i,c):
    rows=GLYPHS[i];im=Image.new('RGBA',(len(rows[0])+2,len(rows)+2));d=ImageDraw.Draw(im)
    for y,row in enumerate(rows,1):
        for x,ch in enumerate(row,1):
            if ch!='.':d.point((x,y),fill=c[4 if ch=='@' else 2 if ch=='+' else 3 if (x+y)%3 else 2])
    return im.resize((im.width*5,im.height*5),Image.Resampling.NEAREST)

def bake_item(group,i,key,assets):
    c=colors(i)
    if group=='Trails':return None,trail(i,c),c
    model={'Headwear':head,'Halos':halo,'Companions':pet}[group](i)
    model.write(assets/'models/wear'/f'{key}.bin')
    atlas=Image.new('RGB',(128,256));d=ImageDraw.Draw(atlas)
    for j,col in enumerate(c):
        for y in range(8):
            shade=1.08-.022*y
            d.line((0,j*8+y,127,j*8+y),fill=tuple(min(255,round(k*shade)) for k in col))
    return atlas,model.icon(c),c
