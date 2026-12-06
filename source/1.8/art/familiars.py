"""Shoulder familiars. Each sculpt has a stationary body and one articulated detail.
Coordinates are local to the shoulder. Positive Z points toward the player's back.
"""
from math import sin, cos, tau, pi
from PIL import ImageColor

NAMES='Vesper Roc|Foxfire Courier|Jade River Dragon|Moonlit Jackalope|Rose Reliquary|Silkmoth Oracle|Furnace Salamander|Abyssal Manta|Belfry Bat|Pocket Orrery|Griffin Scribe|Dune Stargazer|Clockwork Wyvern|Thornhart|Ferryman Lamp|Oathkeeper Raven|Winter Fenrir|Amethyst Lindworm|Sun Disc Scarab|Cinder Koi'
PALETTES=[
 '201c35 373354 675895 ba9ff5 f5deac','341e2c 7a3840 ce6943 f1cd91 8cfbef',
 '163136 24615b 42ab8d c9b27a ffebac','302b47 635773 a299b4 d1b985 fcf3dc',
 '242d36 435751 952e58 e18193 f3d598','25243d 454668 9179ad e6bbcf fff0b7',
 '2c222b 463b47 86544a ec793b ffdd7e','122c40 255068 3b8190 87d9d2 eaf1b8',
 '241d35 413451 76465d d2a378 ffe7a1','1d2238 454966 7c6abb d1a267 fde3a7',
 '292838 605265 99764e e1bd84 f8ead0','35293b 635263 b99a7d f3d2af a2e4e3',
 '282b37 494350 906049 d09763 b2f0d7','202c30 384740 776051 b4a382 eba5ae',
 '242b38 3b4657 7c635b cca972 88efd9','151c2e 29354d 4a5876 b09965 e8d0a1',
 '20293a 3b4e66 74849a d6dde1 9df1ef','271e3c 4b345f 8c5aaa c2a1df fae2bb',
 '1c2938 294e60 328984 c5a05c fee995','2e2436 674052 bb5c4b f3ac69 ffe3aa']
def palette(i):return [ImageColor.getrgb('#'+v) for v in PALETTES[i].split()]

def fin(m,root,mid,tip,width,depth,col):
    # Raised center ridge and curved, tapering outline. The underside closes the form.
    rings=[]
    for p,w,h in [(root,.12,.12),(mid,width,depth),(tip,.03,.03)]:
        x,y,z=p
        rings.append([(x,y-h,z),(x+w,y,z),(x,y+h,z),(x-w,y,z)])
    m.skin([[root]*4]+rings+[[tip]*4],col)

def hull(m,sections,col,n=9):
    rings=[[(x+w*cos(k*tau/n),y+h*sin(k*tau/n),z) for k in range(n)] for x,y,z,w,h in sections]
    m.skin([[sections[0][:3]]*n]+rings+[[sections[-1][:3]]*n],col)

def hoop(m,x,y,z,r,thick,col,tilt=0):
    pts=[(x+r*cos(a),y+r*sin(a)*cos(tilt),z+r*sin(a)*sin(tilt)) for a in (k*tau/18 for k in range(18))]
    m.tube(pts,[thick]*18,col,5,True)

def eyes(m,x,y,z):
    for s in (-1,1):
        m.oval(s*x,y,z,.26,.2,.22,0,7,3)
        m.oval(s*x,y-.02,z-.15,.14,.11,.12,4,6,3)

def ears(m,x,y,z,height,spread):
    for s in (-1,1):
        pts=[(s*x,y,z),(s*(x+.2),y-.55,z+.1),(s*(x+spread),y-height,z+.3)]
        m.tube(pts,[.62,.5,.035],2,6)
        m.tube([(a,b,c-.26) for a,b,c in pts],[.27,.21,.015],3,5)

def antlers(m,x,y,z,size):
    for s in (-1,1):
        pts=[(s*(x+a*size),y-b*size,z+c*size) for a,b,c in [(0,0,0),(.5,.7,.4),(.85,1.5,.7),(.7,2.2,1)]]
        m.tube(pts,[.26,.22,.14,.02],3,6)
        for j in (1,2):
            a,b,c=pts[j];m.tube([pts[j],(a+s*.55,b-.35,c-.25),(a+s*.64,b-.85,c-.4)],[.16,.12,.01],3,5)

def feather(m,s,j,scale=1,col=2):
    fin(m,(s*.62,-1.65,.15),(s*(1.2+.36*j)*scale,-1.6-j*.22,.65+j*.1),
        (s*(1.7+.52*j)*scale,-1.8-j*.41,2.3+j*.31),.51,.24,col)
def fox(m,a,i):
    hull(m,[(0,-1.1,-1.1,.45,.6),(0,-1.15,-.4,.9,1.1),(0,-.95,.8,1.17,.92),(0,-.85,1.5,.65,.62)],1)
    hull(m,[(0,-1.88,-2.7,.18,.15),(0,-2,-2.35,.52,.41),(0,-2.35,-1.55,1.04,.87),(0,-2.28,-.55,.76,.67)],2)
    ears(m,.64,-2.9,-1.3,2 if i==11 else 1.35,1.15 if i==11 else .45);eyes(m,.64,-2.45,-2.02)
    for s in (-1,1):
        fin(m,(s*.92,-2.3,-1.55),(s*1.13,-2,-1.42),(s*.72,-1.55,-1.25),.42,.19,3)
        m.oval(s*.65,-.22,-.63,.32,.29,.62,0,7,3)
    if i==1:
        for j in range(3):
            x=(j-1)*1.08
            pts=[(0,-.75,1.2),(x*.75,-.8,2.2),(x*1.35,-1.8,2.7),(x*1.6,-2.55-.35*(j%2),2.05),(x*1.8,-2.95,1.6)]
            a.tube(pts[:4],[.31,.56,.47,.28],2,7);a.tube(pts[3:],[.29,.01],4,7)
        m.oval(.9,-1,.15,.41,.47,.49,3,6,3)
    else:
        a.tube([(0,-.7,1.1),(1.2,-.7,2),(1.8,-1.45,1.7),(1.45,-1.9,1.35)],[.47,.57,.42,.02],3,7)
        hoop(m,-.64,-2.45,-2.17,.37,.09,3)
        m.tube([(-.95,-2.5,-2),(-1.17,-2,-1.4),(-.97,-1.2,-.7)],[.07,.07,.07],3,5)

def bird(m,a,i):
    hull(m,[(0,-2.05,-1.65,.36,.49),(0,-1.75,-1,1.11,1.2),(0,-1.32,.55,1.03,.94),(0,-1.15,1.9,.47,.39)],1)
    hull(m,[(0,-2.88,-2.22,.46,.42),(0,-2.92,-1.65,.93,.83),(0,-2.65,-.8,.78,.7)],2)
    m.tube([(0,-2.84,-2.15),(0,-2.8,-2.8),(0,-2.52,-3.1)],[.41,.28,.04],3 if i==10 else 0,6);eyes(m,.61,-3.03,-2.06)
    for s in (-1,1):
        for j in range(3):feather(a,s,j,1.17 if i==0 else .71,1+j%2)
        m.tube([(s*.56,-.8,-.3),(s*.61,-.25,-.4),(s*.6,-.14,-1)],[.16,.14,.045],3,5)
    if i==0:
        for j in (-1,0,1):fin(m,(j*.19,-3.43,-1.1),(j*.36,-3.9,-.9),(j*.48,-4.2+.2*abs(j),0),.24,.14,3)
    elif i==10:
        a.tube([(0,-1,1.4),(.65,-1,2.5),(.94,-1.7,2.9)],[.38,.23,.09],2,6)
        fin(m,(.03,-2.68,-2.72),(.61,-3,-2.8),(1.5,-3.6,-2.95),.22,.15,4)
    else:
        hoop(m,0,-2.02,-2.92,.43,.085,3)
        m.tube([(0,-1.62,-2.92),(0,-1.1,-2.92),(.3,-1.1,-2.92)],[.1,.11,.1],3,5)

def dragon(m,a,i):
    count=17
    pts=[(1.36*cos(t),-1.1-.25*t,1.35*sin(t)) for t in (j*.32 for j in range(count))]
    m.tube(pts,[.18+.032*j for j in range(count)],2,8)
    x,y,z=pts[-1];m.tube([pts[-1],(.7,-2.95,-.8),(.35,-3.25,-1.5),(0,-3.15,-2.5)],[.60,.63,.68,.28],2,8)
    for s in (-1,1):
        m.oval(.35+s*.4,-3.48,-1.74,.17,.15,.17,4,6,3)
        m.tube([(.35+s*.34,-3.62,-1.25),(.35+s*.7,-4,-.95),(.35+s*.8,-4.4,-.64)],[.2,.14,.01],3,6)
    for j in range(2,16,3):
        x,y,z=pts[j];fin(m,(x,y-.22,z),(x*.99,y-.55,z+.12),(x,y-.81,z+.32),.19,.11,3)
    if i==2:
        for s in (-1,1):a.tube([(s*.22,-3.13,-2.38),(s*.88,-3.19,-2.81),(s*1.56,-3.45,-2.52),(s*1.67,-3.8,-2.2)],[.105,.085,.065,.025],4,5)
    elif i==17:
        for j in range(4):
            x,y,z=pts[j*3];a.oval(x,y-.7,z,.26,.65+.13*j,.29,3+j%2,5,2,.14)
    else:
        for s in (-1,1):
            wing(a,s,(.6,-2,0),(2,-3.9,-.2),(3.3,-4.45,.5),(2.65,-2.7,2.15),3)
        hoop(m,.25,-2.55,-1.64,.44,.11,3,1.05)

def wing(m,s,root,elbow,tip,trailing,col):
    # A vaulted membrane with an upper ridge and a distinct underside.
    pts=[(s*x,y,z) for x,y,z in (root,elbow,tip,trailing)]
    center=tuple(sum(p[k] for p in pts)/4 for k in range(3))
    top=[(center[0],center[1]-.4,center[2])]*4;bottom=[(center[0],center[1]+.29,center[2])]*4
    m.skin([top,pts,bottom],col);m.tube(pts[:3],[.22,.16,.025],1,5)
    m.tube([pts[0],center,pts[3]],[.13,.10,.035],3,5)

def aquatic(m,a,i):
    if i==7:
        hull(m,[(0,-1.85,-2.3,.22,.24),(0,-1.9,-1,1.23,.7),(0,-1.6,1,.72,.45),(0,-1.55,2,.22,.2)],2)
        for s in (-1,1):
            wing(a,s,(.5,-1.7,-1),(1.67,-2.3,-1.4),(3.1,-2.8,.3),(1.27,-1.45,1.47),2)
            m.oval(s*.65,-2.32,-1.24,.2,.14,.22,4,6,3)
        m.tube([(0,-1.6,1.7),(.4,-1.47,2.8),(.13,-2,3.7),(-.34,-2.3,4)],[.28,.19,.1,.02],3,6)
    else:
        hull(m,[(0,-2,-2.6,.34,.43),(0,-2,-1.7,.88,.88),(0,-1.85,-.3,1,1.05),(0,-1.9,1.1,.55,.69),(0,-2,1.85,.24,.37)],2)
        eyes(m,.65,-2.28,-1.97)
        for s in (-1,1):
            wing(a,s,(.04,-2,1.7),(.7,-2.59,2.27),(1.23,-2.8,3.37),(.42,-1.93,2.77),3)
            fin(m,(s*.71,-2,-.85),(s*1.12,-2,-.45),(s*1.5,-2.25,.3),.34,.18,4)
        for j in range(3):m.oval(0,-2.78+j*.09,-1.28+j*.7,.54-j*.09,.19,.38,3 if j%2 else 4,7,3)

def totem(m,a,i):
    if i==9:
        m.oval(0,-2.2,0,.77,.82,.78,4,8,4)
        hoop(m,0,-2.2,0,1.26,.16,2,1.16)
        hoop(a,0,-2.2,0,1.76,.14,3,-.65);a.oval(1.73,-2.15,0,.45,.45,.45,2,8,4)
        m.tube([(0,-.5,0),(0,-.06,0)],[.42,.78],3,8)
    else:
        rose=i==4
        m.oval(0,-1,0,1.19,.32,1.1,1);m.oval(0,-3.25,0,1,.32,.94,3)
        for j in range(4):
            x,z=cos(j*pi/2),sin(j*pi/2)
            m.tube([(x*.76,-1,z*.76),(x*1.08,-2.05,z*1.08),(x*.78,-3.24,z*.78),(x*.3,-3.7,z*.3)],[.14,.115,.15,.1],3,5)
        hoop(m,0,-4.02,0,.46,.115,3)
        if rose:
            for j in range(5):
                t=j*tau/5;a.oval(.39*cos(t),-2.15,.39*sin(t),.45,.53,.39,2+j%2,7,4,.12*cos(t))
            a.oval(0,-2.34,0,.33,.37,.33,4,7,4)
        else:
            a.tube([(0,-1.22,0),(-.22,-1.7,.06),(.17,-2.25,.1),(-.05,-2.88,0)],[.16,.52,.38,.015],4,8)

def ground(m,a,i):
    hull(m,[(0,-1.65,-1.4,.49,.65),(0,-1.4,-.7,1.01,1.04),(0,-1.1,.75,.98,.77),(0,-1.03,1.57,.55,.58)],2)
    long=i==13
    m.tube([(0,-1.8,-.83),(0,-2.62,-1.14),(0,-3.11,-1.4)],[.71,.51,.54],2,8)
    hull(m,[(0,-3,-2.62,.24,.25),(0,-3.07,-2.21,.54,.44),(0,-3.25,-1.54,.75,.6),(0,-3.12,-.99,.51,.46)],2)
    for s in (-1,1):
        m.oval(s*.49,-3.31,-2,.14,.16,.16,4,6,3)
        for z in (-.83,.93):m.tube([(s*.67,-1.2,z),(s*.76,-.65,z+.09),(s*.78,-.08,z-.09)],[.26,.22,.16],1,6)
    if i in (3,13):
        ears(m,.49,-3.51,-1.47,1.45 if not long else .8,.48);antlers(a,.5,-3.61,-1.28,1 if long else .62)
        if not long:hoop(m,-.12,-2.26,.96,1.28,.13,3,.16)
    else:
        ears(m,.51,-3.57,-1.25,1.08,.56)
        for s in (-1,1):
            for j in range(3):fin(m,(s*.52,-2.64,-.94),(s*(.86+j*.12),-2.14,-.74+j*.21),(s*(.94+j*.1),-1.56,-.45+j*.22),.30,.22,3)
        a.tube([(0,-1.24,1.32),(.49,-1.5,2.22),(.76,-2.2,2.83),(.38,-2.61,3.2)],[.43,.51,.37,.02],3,7)

def other(m,a,i):
    if i==5:
        m.oval(0,-1.8,0,.46,.52,1.47,1)
        for s in (-1,1):
            wing(a,s,(.15,-1.95,-.64),(1.41,-3.22,-.99),(3.15,-3.61,-.7),(1.94,-2.5,.66),2)
            wing(a,s,(.18,-1.75,.22),(1.44,-2.48,.7),(2.13,-2.52,2.36),(.73,-2.31,1.82),3)
            a.oval(s*1.83,-2.97,-.27,.30,.2,.33,4,7,3)
            m.tube([(s*.15,-1.98,-1.2),(s*.52,-2.62,-1.67),(s*.81,-2.77,-1.84)],[.1,.07,.14],3,5)
    elif i==18:
        m.oval(0,-1.38,0,.88,.6,1.47,1)
        for s in (-1,1):
            m.oval(s*.48,-1.61,-.04,.49,.57,1.19,2)
            for j in range(3):m.tube([(s*.7,-1,-.8+j*.8),(s*1.28,-1.32,-1+j*.82),(s*1.56,-.74,-1.2+j*.98)],[.13,.12,.045],3,5)
            m.tube([(s*.47,-1.46,-1.09),(s*.76,-1.76,-1.85),(s*.51,-2.3,-2.39)],[.17,.12,.08],3,5)
        a.oval(0,-2.53,-2.11,.64,.64,.64,4,9,5);hoop(a,0,-2.53,-2.11,.8,.09,3)
    elif i==8:
        m.oval(0,-1.75,0,.85,.99,.67,1);ears(m,.48,-2.28,-.12,1.15,.49);eyes(m,.37,-2.03,-.56)
        for s in (-1,1):
            wing(a,s,(.47,-1.87,0),(1.58,-3.32,-.35),(3.27,-3.61,.25),(2.35,-1.98,.93),2)
            wing(a,s,(.47,-1.87,0),(2.35,-1.98,.93),(1.83,-1.37,1.36),(.76,-1.07,1.17),2)
        m.oval(0,-.72,0,.4,.37,.38,3,7,3)
    else:
        hull(m,[(0,-1,-2,.5,.37),(0,-1.13,-1.38,.92,.58),(0,-.85,0,.88,.53),(0,-.76,1.45,.47,.37)],1)
        eyes(m,.52,-1.43,-1.86)
        for s in (-1,1):
            for z in (-1,1):m.tube([(s*.62,-.75,z),(s*1.12,-.38,z+.17),(s*1.39,-.18,z-.11)],[.25,.18,.09],2,6)
        a.tube([(0,-.78,1.26),(.48,-.94,2.29),(.91,-1.32,3.14),(.88,-1.98,3.41)],[.4,.34,.21,.03],3,7)
        for j in range(4):fin(m,(0,-1.4,-1+j*.58),(0,-1.98,-.88+j*.58),(0,-2.41+j*.13,-.62+j*.58),.25,.18,4)

def sculpt(mesh,detail,i):
    if i in (0,10,15):bird(mesh,detail,i)
    elif i in (1,11):fox(mesh,detail,i)
    elif i in (2,12,17):dragon(mesh,detail,i)
    elif i in (3,13,16):ground(mesh,detail,i)
    elif i in (4,9,14):totem(mesh,detail,i)
    elif i in (7,19):aquatic(mesh,detail,i)
    else:other(mesh,detail,i)
