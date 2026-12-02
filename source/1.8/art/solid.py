"""Bake closed tapered surfaces and render catalog thumbnails from their actual faces."""
import math
import struct
from PIL import Image, ImageDraw
from atelier import colors

def unit(v):
    n=math.sqrt(sum(x*x for x in v))
    return tuple(x/n for x in v)
def cross(a,b):return (a[1]*b[2]-a[2]*b[1],a[2]*b[0]-a[0]*b[2],a[0]*b[1]-a[1]*b[0])
def delta(a,b):return tuple(x-y for x,y in zip(a,b))

class Mesh:
    def __init__(self):self.faces=[]
    def skin(self,rings,col):
        # Rings share all seams. Each strip ends at the next ring exactly once.
        for a,b in zip(rings,rings[1:]):
            for j in range(len(a)):
                k=(j+1)%len(a);poly=(a[j],a[k],b[k],b[j])
                norm=cross(delta(poly[1],poly[0]),delta(poly[3],poly[0]))
                if sum(x*x for x in norm)<1e-12:
                    norm=cross(delta(poly[2],poly[0]),delta(poly[3],poly[0]))
                if sum(x*x for x in norm)>1e-12:self.faces.append((col,unit(norm),poly))
    def tube(self,pts,radii,col,n=6,closed=False):
        rings=[]
        for j,(p,r) in enumerate(zip(pts,radii)):
            a=pts[(j-1)%len(pts)] if closed or j else pts[j]
            b=pts[(j+1)%len(pts)] if closed or j+1<len(pts) else pts[j]
            t=unit(delta(b,a));ref=(0,1,0) if closed else (0,0,1)
            if abs(sum(x*y for x,y in zip(t,ref)))>.97:ref=(1,0,0)
            u=unit(cross(ref,t));v=cross(t,u)
            rings.append([tuple(p[d]+r*(u[d]*math.cos(k*math.tau/n)+v[d]*math.sin(k*math.tau/n)) for d in range(3)) for k in range(n)])
        if closed:self.skin(rings+[rings[0]],col)
        else:self.skin([[pts[0]]*n]+rings+[[pts[-1]]*n],col)
    def oval(self,x,y,z,w,h,d,col,n=8,bands=5,lean=0):
        rings=[]
        for row in range(bands+1):
            t=math.pi*row/bands;r=math.sin(t);height=math.cos(t)
            rings.append([(x+w*r*math.cos(k*math.tau/n)+lean*height,y+h*height,z+d*r*math.sin(k*math.tau/n)) for k in range(n)])
        self.skin(rings,col)
    def save(self,p,palette):
        with p.open('wb') as f:
            f.write(struct.pack('>H',len(self.faces)))
            for col,n,points in self.faces:f.write(struct.pack('>I15f',int.from_bytes(bytes((255,*palette[col])), 'big'),*n,*(v/16 for pt in points for v in pt)))
    def image(self,pal,angle=.33):
        faces=[];cs,sn=math.cos(angle),math.sin(angle)
        for col,n,points in self.faces:
            q=[(x*cs+z*sn,y*.95+(z*cs-x*sn)*.31,(z*cs-x*sn)*.95-y*.31) for x,y,z in points]
            shade=.78+.26*abs(n[0]*.4+n[1]*.8+n[2]*.45)
            faces.append((sum(pt[2] for pt in q),q,tuple(min(255,int(k*shade)) for k in pal[col])))
        xs=[p[0] for _,q,_ in faces for p in q];ys=[p[1] for _,q,_ in faces for p in q]
        scale=185/max(max(xs)-min(xs),max(ys)-min(ys))
        im=Image.new('RGBA',(192,192));d=ImageDraw.Draw(im)
        for _,q,c in sorted(faces,key=lambda f:-f[0]):d.polygon([((x-min(xs))*scale+3,(y-min(ys))*scale+3) for x,y,z in q],fill=c)
        return im.crop(im.getbbox())

def head(m,i):
    kind=i%4;stage=i//4
    if kind%2:
        band=[(4.65*math.sin(t*math.pi/8),-8.4-.32*math.cos(t*math.pi/8),-4.65*math.cos(t*math.pi/8)) for t in range(16)]
        m.tube(band,[.26]*16,3,6,True)
    for side in (-1,1):
        def p(x,y,z):return (side*x,y,z)
        if kind==0:
            pts=[p(3.5,-7.8,-1),p(4.8,-9.3,-.4),p(5.8+stage*.15,-11,.7),p(6.1,-12.5,2),p(5.4,-14,2.8)]
            m.tube(pts,[.8,.75,.53,.33,0],2,7)
            for j in range(1,3+stage%2):
                x,y,z=pts[j];m.tube([pts[j],(x+side*.95,y-.65,z-.35),(x+side*1.25,y-2,z-.9)],[.45,.32,0],3,5)
        elif kind==2:
            height=3.3+stage*.44
            m.tube([p(3,-7.7,-.1),p(3.7,-8.8,0),p(4.5,-9.6,.3),p(5.1,-8-height,.7)],[1.25,1.05,.68,0],2,7)
            m.oval(*p(3.9,-9,-.7),.43,.87,.32,3,6,3,side*-.27)
        else:
            band=[p(4.65*math.sin(t*math.pi/8),-8.4-.32*math.cos(t*math.pi/8),-4.65*math.cos(t*math.pi/8)) for t in range(9)]
            for j in range(1,4):
                x,y,z=band[j];tip=(x+side*.5,y-1.55-(j+stage)%3*.45,z-.3)
                m.tube([(x,y,z),(x+side*.2,y-.7,z-.2),tip],[.45,.35,0],2,5)
            if kind==3:m.oval(*p(4.65,-7.35,-1),.35,.78,.35,3,6,3)
    if kind%2:m.oval(0,-9,-4.75,.69,.85,.45,4,6,4)

def halo(m,i):
    n=24;kind=i%5;stage=i//5
    def point(a,r):return (r*math.cos(a),-12.65+.8*math.sin(a)+.24*math.sin((2+stage)*a),r*math.sin(a))
    ring=[point(j*math.tau/n,5.6) for j in range(n)]
    m.tube(ring,[.23+.055*stage]*n,2,6,True)
    for j in range(5+i%4):
        a=j*math.tau/(5+i%4);x,y,z=point(a,5.6)
        if kind%2==0:m.oval(x,y-.3,z,.39,.55+stage*.12,.39,3,5,3)
        else:m.tube([(x,y,z),point(a+.12,6.35),(x*1.23,y-.85,z*1.23)],[.27,.24,0],3,5)
    if kind in (0,3):m.tube([point(j*math.tau/n,4.6) for j in range(n)],[.13]*n,3,4,True)

def companion(m,i):
    def ball(x,y,z,w,h,d,c,n=8,b=4,lean=0):m.oval(6.7+x,y-.4,z,w,h,d,c,n,b,lean)
    def stroke(pts,rs,c):m.tube([(6.7+x,y-.4,z) for x,y,z in pts],rs,c,6)
    if i in (4,9,14,19):
        ball(0,-2.6,0,1.15,1.4,1,3);ball(0,-2.65,-.65,.62,.86,.55,4)
        if i in (4,14):
            for h in (-4,-1.2):ball(0,h,0,1.45,.36,1.27,1)
            for s in (-1,1):stroke([(s,-1.4,0),(s*1.3,-2.6,0),(s,-3.9,0),(0,-4.8,0)],[.13,.13,.14,.1],2)
        else:
            for s in (-1,1):stroke([(s*.6,-1.9,0),(s*1.5,-2.9,.1),(s*1.1,-4.3,0)],[.45,.28,0],2)
        return
    if i in (5,7,8,18):
        ball(0,-2,0,.62,.65,1.75,1)
        for s in (-1,1):
            for j in range(2 if i!=18 else 1):
                ball(s*(1.05+j*.46),-2-j*.42,-.42+j*1.15,1.25,.28 if i!=5 else .63,1.3-j*.18,2+j,7,4,s*.48)
            stroke([(s*.28,-2.4,-1),(s*.75,-2.9,-1.65)],[.12,.04],3)
        if i==7:stroke([(0,-2,1),(0,-2.1,2.4),(.4,-2,3.2)],[.27,.16,0],2)
        return
    bird=i in (0,10,15);dragon=i in (2,6,12,17);hare=i in (3,13)
    ball(0,-1.55,.45,1.35,1.6,1.47,2);ball(0,-1.47,-.65,.9,1.13,.48,3)
    ball(0,-3.26,-.36,1.53,1.19,1.26,2,10)
    for s in (-1,1):
        if bird:ball(s*.7,-3.35,-1.26,.65,.61,.32,3)
        ball(s*.69,-3.45,-1.51,.24,.27,.18,0);ball(s*.67,-3.56,-1.64,.085,.09,.06,4,5,3)
        ball(s*.62,-.18,-.33,.44,.26,.55,1)
        if bird:ball(s*1.22,-1.7,.57,.48,1.3,.86,1,7,4,s*.17)
        elif dragon:
            stroke([(s*.8,-4,-.2),(s*1.1,-4.65,.35),(s*1.24,-4.94,.78)],[.37,.21,0],3)
            if i==12:ball(s*1.4,-1.9,1,.72,.32,1.2,3)
        else:
            h=2.2 if hare or i==11 else 1.4
            stroke([(s*.74,-4.03,-.1),(s*.98,-4.4,0),(s*1.27,-4.03-h,.24)],[.61,.44,0],2)
        if i==13:stroke([(s*.82,-4.2,.15),(s*1.45,-4.9,.72),(s*1.3,-5.5,1)],[.22,.16,0],3)
    if bird:stroke([(0,-3,-1.35),(0,-2.89,-2.05)],[.35,0],3)
    else:
        ball(0,-2.98,-1.46,.72,.44,.79,3);ball(0,-3,-2.13,.3,.2,.19,0)
        if hare:ball(0,-.95,1.9,.59,.57,.6,4)
        else:stroke([(0,-1,1.25),(.35,-1.18,2.25),(1.1,-1.74,2.75),(1.65,-2.15,2.64)],[.56,.52,.37,0],2)

def bake(group,i,key,assets):
    mesh=Mesh();{'Headwear':head,'Halos':halo,'Companions':companion}[group](mesh,i)
    folder=assets/'models/solid';folder.mkdir(parents=True,exist_ok=True)
    mesh.save(folder/f'{key}.bin',colors(i))
    return mesh.image(colors(i))
