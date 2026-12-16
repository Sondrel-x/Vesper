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

MAGIC=b'VSM2'
LIGHT=unit((.35,-.85,-.4))   # model space: -Y is up, -Z is the face side

def lerp(a,b,t):return tuple(x+(y-x)*t for x,y in zip(a,b))
def clamp8(v):return max(0,min(255,int(round(v))))

def catmull(pts,radii,steps,closed=False):
    """Resample a polyline with a Catmull-Rom spline so curves stay round up close."""
    if len(pts)<3 or steps<=1:return list(pts),list(radii)
    n=len(pts);out=[];rad=[]
    segs=n if closed else n-1
    for i in range(segs):
        p0=pts[(i-1)%n] if closed or i>0 else pts[0]
        p1=pts[i];p2=pts[(i+1)%n]
        p3=pts[(i+2)%n] if closed or i+2<n else pts[-1]
        r1=radii[i];r2=radii[(i+1)%n]
        for k in range(steps):
            t=k/steps;t2=t*t;t3=t2*t
            out.append(tuple(.5*((2*b)+(-a+c)*t+(2*a-5*b+4*c-d)*t2+(-a+3*b-3*c+d)*t3) for a,b,c,d in zip(p0,p1,p2,p3)))
            rad.append(r1+(r2-r1)*t)
    if not closed:out.append(pts[-1]);rad.append(radii[-1])
    return out,rad

class Mesh:
    """Quads with smooth per-vertex normals and colours.

    Faces are (palette index, face normal, 4 points) for flat painted surfaces,
    or the same plus a dict with per-vertex 'normals', 'tint' (0..1 position
    along the part) and 'glow'. The palette is applied in save()/image().
    """
    def __init__(self):self.faces=[]
    def skin(self,rings,col,normals=None,tints=None,glow=False):
        # Rings share all seams. Each strip ends at the next ring exactly once.
        for r,(a,b) in enumerate(zip(rings,rings[1:])):
            for j in range(len(a)):
                k=(j+1)%len(a);poly=(a[j],a[k],b[k],b[j])
                norm=cross(delta(poly[1],poly[0]),delta(poly[3],poly[0]))
                if sum(x*x for x in norm)<1e-12:
                    norm=cross(delta(poly[2],poly[0]),delta(poly[3],poly[0]))
                if sum(x*x for x in norm)<=1e-12:continue
                fn=unit(norm)
                if normals is None:self.faces.append((col,fn,poly));continue
                vn=(normals[r][j],normals[r][k],normals[r+1][k],normals[r+1][j])
                # Keep normals on the outside even where a ring pinches to a point.
                vn=tuple(n if sum(x*y for x,y in zip(n,fn))>-.2 else fn for n in vn)
                tn=(tints[r],tints[r],tints[r+1],tints[r+1]) if tints else (.5,)*4
                self.faces.append((col,fn,poly,{'normals':vn,'tint':tn,'glow':glow}))
    def tube(self,pts,radii,col,n=6,closed=False,glow=False,detail=None):
        # Rings already have many points; open curves need more help to look round.
        pts,radii=catmull(pts,radii,detail or (2 if closed else 3),closed)
        n=max(int(n*1.6),10)
        rings=[];norms=[];tints=[]
        for j,(p,r) in enumerate(zip(pts,radii)):
            a=pts[(j-1)%len(pts)] if closed or j else pts[j]
            b=pts[(j+1)%len(pts)] if closed or j+1<len(pts) else pts[j]
            t=unit(delta(b,a));ref=(0,1,0) if closed else (0,0,1)
            if abs(sum(x*y for x,y in zip(t,ref)))>.97:ref=(1,0,0)
            u=unit(cross(ref,t));v=cross(t,u)
            dirs=[tuple(u[d]*math.cos(k*math.tau/n)+v[d]*math.sin(k*math.tau/n) for d in range(3)) for k in range(n)]
            rings.append([tuple(p[d]+r*q[d] for d in range(3)) for q in dirs])
            norms.append(dirs);tints.append(j/max(1,len(pts)-1))
        if closed:
            self.skin(rings+[rings[0]],col,norms+[norms[0]],[.5]*(len(rings)+1),glow)
        else:
            t0=unit(delta(pts[0],pts[1]));t1=unit(delta(pts[-1],pts[-2]))
            self.skin([[pts[0]]*n]+rings+[[pts[-1]]*n],col,[[t0]*n]+norms+[[t1]*n],[0]+tints+[1],glow)
    def oval(self,x,y,z,w,h,d,col,n=8,bands=5,lean=0,glow=False):
        n=max(n*2,12);bands=max(bands*2,8)
        rings=[];norms=[];tints=[]
        for row in range(bands+1):
            t=math.pi*row/bands;r=math.sin(t);height=math.cos(t)
            ring=[];nr=[]
            for k in range(n):
                c,s_=math.cos(k*math.tau/n),math.sin(k*math.tau/n)
                ring.append((x+w*r*c+lean*height,y+h*height,z+d*r*s_))
                nr.append(unit((r*c/max(w,1e-3),height/max(h,1e-3),r*s_/max(d,1e-3))) if r>1e-6 else (0,1 if height>0 else -1,0))
            rings.append(ring);norms.append(nr);tints.append(1-row/bands)
        self.skin(rings,col,norms,tints,glow)

    # Material: dark base deepening toward the root, the enamel colour in the
    # middle, a lighter tone at the tip, plus a soft baked sheen from above.
    @staticmethod
    def shade(pal,col,tint,normal,glow):
        if glow:
            core=pal[min(col,len(pal)-1)];hot=pal[-1]
            return tuple(clamp8(c) for c in lerp(core,hot,.35+.4*tint))
        lo=pal[max(col-1,0)];mid=pal[col];hi=pal[min(col+1,len(pal)-1)]
        rgb=lerp(lo,mid,min(1,tint*2.2)) if tint<.45 else lerp(mid,hi,min(1,(tint-.45)*1.1))
        facing=max(0,sum(a*b for a,b in zip(normal,LIGHT)))
        rim=1-abs(normal[2])
        k=.82+.18*facing
        sheen=40*facing**10+10*rim**3
        return tuple(clamp8(c*k+sheen) for c in rgb)

    def save(self,p,palette):
        with p.open('wb') as f:
            f.write(MAGIC);f.write(struct.pack('>I',len(self.faces)))
            for face in self.faces:
                col,n,points=face[:3];extra=face[3] if len(face)>3 else None
                rgb=palette[col]
                painted=rgb==(255,255,255) and extra is None
                flags=(1 if extra and extra['glow'] else 0)|(2 if painted else 0)|(0 if extra else 4)
                f.write(struct.pack('>B',flags))
                if not extra:
                    # Flat faces (painted wing shells) keep one normal and colour.
                    f.write(struct.pack('>3fI',*n,int.from_bytes(bytes((255,*rgb)),'big')))
                    for pt in points:f.write(struct.pack('>3f',*(q/16 for q in pt)))
                    continue
                for v,pt in enumerate(points):
                    vn=extra['normals'][v];c=self.shade(palette,col,extra['tint'][v],vn,extra['glow'])
                    argb=int.from_bytes(bytes((255,*c)),'big')
                    f.write(struct.pack('>6fI',*(q/16 for q in pt),*vn,argb))

    def image(self,pal,angle=.33,size=192):
        """Thumbnail drawn from the baked faces, supersampled for clean edges."""
        ss=4;faces=[];cs,sn=math.cos(angle),math.sin(angle)
        def view(x,y,z):return (x*cs+z*sn,y*.95+(z*cs-x*sn)*.31,(z*cs-x*sn)*.95-y*.31)
        for face in self.faces:
            col,n,points=face[:3];extra=face[3] if len(face)>3 else None
            q=[view(*pt) for pt in points]
            if extra:
                cols=[self.shade(pal,col,extra['tint'][v],extra['normals'][v],extra['glow']) for v in range(4)]
                avg_n=unit(tuple(sum(c[d] for c in extra['normals']) for d in range(3)))
                base=tuple(sum(c[d] for c in cols)/4 for d in range(3))
                light=1 if extra['glow'] else .72+.38*max(0,avg_n[0]*.3-avg_n[1]*.8-avg_n[2]*.5)
            else:
                base=pal[col];light=.78+.26*abs(n[0]*.4+n[1]*.8+n[2]*.45)
            faces.append((sum(pt[2] for pt in q),q,tuple(clamp8(k*light) for k in base)))
        xs=[p[0] for _,q,_ in faces for p in q];ys=[p[1] for _,q,_ in faces for p in q]
        scale=(size*ss-8*ss)/max(max(xs)-min(xs),max(ys)-min(ys))
        im=Image.new('RGBA',(size*ss,size*ss));d=ImageDraw.Draw(im)
        for _,q,c in sorted(faces,key=lambda f:-f[0]):
            d.polygon([((x-min(xs))*scale+4*ss,(y-min(ys))*scale+4*ss) for x,y,z in q],fill=c)
        im=im.resize((size,size),Image.Resampling.LANCZOS)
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
            if kind==3:m.oval(*p(4.65,-7.35,-1),.35,.78,.35,3,6,3,glow=True)
    if kind%2:m.oval(0,-9,-4.75,.69,.85,.45,4,6,4,glow=True)

def halo(m,i):
    n=24;kind=i%5;stage=i//5
    def point(a,r):return (r*math.cos(a),-12.65+.8*math.sin(a)+.24*math.sin((2+stage)*a),r*math.sin(a))
    ring=[point(j*math.tau/n,5.6) for j in range(n)]
    m.tube(ring,[.23+.055*stage]*n,2,6,True)
    for j in range(5+i%4):
        a=j*math.tau/(5+i%4);x,y,z=point(a,5.6)
        if kind%2==0:m.oval(x,y-.3,z,.39,.55+stage*.12,.39,3,5,3,glow=kind==0)
        else:m.tube([(x,y,z),point(a+.12,6.35),(x*1.23,y-.85,z*1.23)],[.27,.24,0],3,5)
    if kind in (0,3):m.tube([point(j*math.tau/n,4.6) for j in range(n)],[.13]*n,3,4,True)

def bake(group,i,key,assets):
    mesh=Mesh()
    folder=assets/'models/solid';folder.mkdir(parents=True,exist_ok=True)
    {'Headwear':head,'Halos':halo}[group](mesh,i)
    mesh.save(folder/f'{key}.bin',colors(i))
    return mesh.image(colors(i))
