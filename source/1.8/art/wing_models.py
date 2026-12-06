"""Closed wing surfaces in player-model pixels, with the shoulder as the origin."""
import math
from PIL import Image, ImageOps
from solid import Mesh, unit, cross, delta


def blade(mesh, base, tip, width, depth, sweep, color):
    """Tapered feather or crystal with a raised keel on both faces."""
    dx, dy, dz = delta(tip, base)
    lateral = unit((-dy, dx, 0))
    normal = unit(cross(unit((dx, dy, dz)), lateral))
    rings = []
    for t, breadth in [(0, .09), (.28, .84), (.57, 1), (.81, .64), (1, .025)]:
        curve = math.sin(math.pi*t)
        center = [base[i] + t*(tip[i]-base[i]) + sweep*curve*lateral[i] for i in range(3)]
        center[2] += curve*depth*.75
        rings.append([tuple(center[i] + breadth*(w*width*lateral[i]+h*depth*normal[i])
                            for i in range(3)) for w,h in [(1,0),(0,1),(-1,0),(0,-.65)]])
    mesh.skin([[base]*4]+rings+[[tip]*4], color)


def build(index, family):
    m=Mesh()
    span=1+(index%3)*.045
    root=(0,0,0); elbow=(5,-4,2.1); wrist=(11,-6.5,3.8)
    m.tube([root,elbow,wrist],[1.15,1.25,.65],1,7)
    if family=='bird':
        for row,count in [(0,8),(1,7),(2,5)]:
            for j in range(count):
                t=j/(count-1)
                base=(1+9*t,-1-5*t,1+2*t+row*.65)
                tip=((5+18*t-row*(1+2*t))*span,15-18*t-row*4.3,4+4*t+row*.62)
                blade(m,base,tip,1.6-row*.17,.58-row*.06,.7,1+(j+row)%3)
                if row==2 or j%2==0:
                    end=tuple(a+(b-a)*.72 for a,b in zip(base,tip))
                    m.tube([(base[0],base[1],base[2]+.5),(end[0],end[1],end[2]+.75)],[.18,.06],3,4)
    elif family=='moth':
        for base,tip,w,c in [(root,(22*span,-10,5),4.7,2),((1,0,1),(19,-2,7),4.1,3),
                              ((1,1,1),(16,7,6),4,2),((2,2,1),(9,13,5),3.2,1)]:
            blade(m,base,tip,w,1.05,1.2,c)
            mid=tuple((a+b)*.5 for a,b in zip(base,tip))
            m.tube([base,(mid[0],mid[1],mid[2]+1.9),tip],[.35,.24,.08],1,5)
        for x,y,z in [(14,-6,5.7),(10,6,5.5)]:
            m.oval(x,y,z,1.35,1.6,.45,0,8,4)
            m.oval(x,y,z+.36,.73,.87,.29,4,8,4)
            m.oval(x,y,z-1.1,.85,1.1,.42,3,8,4)
    elif family=='dragon':
        # Closed, scalloped membrane bays drape between fingers fanning from the wrist.
        tips=[(23*span,-7,5),(22,0,8),(18,7,9),(11,12,7),(5,11,5),root]
        for a,b in zip(tips,tips[1:]):
            scallop=tuple((a[i]+b[i])*.37+wrist[i]*.26 for i in range(3))
            center=tuple((wrist[i]+a[i]+b[i])/3 for i in range(3))
            rim=[wrist,a,scallop,b]
            for k in range(4):
                lo,hi=rim[k],rim[(k+1)%4]
                top=(center[0],center[1],center[2]+.96)
                back=(center[0],center[1],center[2]-.52)
                for p,q,peak in [(lo,hi,top),(hi,lo,back)]:
                    n=unit(cross(delta(q,p),delta(peak,p)))
                    if (n[2]>0)!=(peak==top):
                        p,q=q,p
                        n=tuple(-v for v in n)
                    m.faces.append((2 if peak==top else 1,n,[p,q,peak,peak]))
        for tip in tips[:-1]:
            mid=tuple((a+b)*.5 for a,b in zip(wrist,tip))
            m.tube([wrist,(mid[0],mid[1]-.6,mid[2]+.8),tip],[.59,.36,.1],3,6)
    else:
        for j in range(7):
            t=j/6
            blade(m,(2+7*t,-2-3*t,1+2*t),((6+16*t)*span,13-21*t,5+4*t),
                  1.7,.95+.3*t,-.25,1+j%3)
        for j in range(4):
            blade(m,(2+j,-2-j*.5,2),(6+j*2.4,3-j*2.2,6),1.3,.85,-.2,3)
    return m


def bake(index,family,key,colors,assets):
    m=build(index,family)
    folder=assets/'models/solid'
    folder.mkdir(parents=True,exist_ok=True)
    m.save(folder/(key+'.bin'),colors)
    left=Mesh()
    for col,(x,y,z),quad in m.faces:
        left.faces.append((col,(-x,y,z),[(-a,b,c) for a,b,c in reversed(quad)]))
    left.save(folder/(key+'_left.bin'),colors)
    side=m.image(colors)
    pair=Image.new('RGBA',(side.width*2,side.height))
    pair.paste(ImageOps.mirror(side));pair.paste(side,(side.width,0))
    return pair
