"""Paint a half-wing at skin resolution, then bake the stepped silhouette into a folded shell."""
from PIL import Image, ImageDraw, ImageOps
from solid import Mesh, cross, delta, unit

SIZE = 48
CLEAR = 255


def feather(d, root, tip, width, ink):
    x,y = root
    u,v = tip
    dx,dy = u-x,v-y
    length = max(1,(dx*dx+dy*dy)**.5)
    def pt(t,offset):
        return (round(x+t*dx-offset*dy/length),round(y+t*dy+offset*dx/length))
    d.polygon([root,pt(.29,-width),pt(.68,-width*.8),tip,pt(.7,width*.48),pt(.42,width),root],
              fill=ink,outline=0)
    d.line([pt(.08,0),pt(.45,-.35),pt(.81,0)],fill=3,width=1)
    d.line([pt(.46,.3),pt(.60,width*.48)],fill=1)
    d.point(pt(.26,-.6),fill=4)


def membrane(index):
    # Width, height and rake of the outer spars give each species its own outline.
    wrist, peak, edge, spur, finger, heel = {
        1: ((24,13),(34,3),(46,21),(43,33),(29,39),(11,35)),
        5: ((26,17),(36,0),(46,19),(46,32),(33,40),(14,37)),
        9: ((19,9),(27,1),(43,20),(39,38),(25,45),(9,35)),
        13:((17,12),(23,2),(45,18),(42,29),(29,44),(12,40)),
        17:((23,15),(30,1),(45,16),(43,37),(26,41),(8,34)),
    }[index]
    root=(0,29)
    im=Image.new('L',(SIZE,SIZE),CLEAR)
    d=ImageDraw.Draw(im)
    d.polygon([root,wrist,peak,edge,spur,(40,30),finger,(24,33),heel,(8,30),(1,33)],
              fill=2)
    # Broad patches give the leather depth on a coarse Minecraft pixel grid.
    for y in range(SIZE):
        for x in range(SIZE):
            if im.getpixel((x,y))==CLEAR: continue
            panel=(x//4+2*(y//4)+index)%7
            shade=1 if y<7 or (x+y//2)%19<3 else 2
            if y>11 and panel in (1,2): shade=3
            im.putpixel((x,y),shade)
    for a,b in [(root,wrist),(wrist,peak),(wrist,edge),(wrist,spur),(wrist,finger),(wrist,heel)]:
        d.line([a,b],fill=0,width=2 if b==edge else 3)
    d.line([peak,edge],fill=1,width=1)
    d.line([root,(9,24),wrist],fill=1,width=1)
    return im


def crest(index):
    # Two tiers of broad, recurved feathers, with a coiled covert over the quills.
    im=Image.new('L',(SIZE,SIZE),CLEAR)
    d=ImageDraw.Draw(im)
    lift=index%5
    for j in range(5):
        y=4+j*4
        d.polygon([(1,22),(9,y+8),(23,y+7),(46-j*3,y-lift),(41-j*3,y+6),
                   (24,y+13),(11,y+13)],fill=1+j%2,outline=0)
        d.line([(7,y+9),(23,y+9),(41-j*3,y+3-lift)],fill=3)
    for j in range(3):
        feather(d,(6+j*3,23),(15+j*5,41-j*2),3.6,2)
    d.arc((4,16,20,30),15,325,fill=3,width=2)
    return im


def blades(index):
    im=Image.new('L',(SIZE,SIZE),CLEAR)
    d=ImageDraw.Draw(im)
    pivot=(13,15)
    for j,(u,v) in enumerate([(46,10),(44,22),(37,34),(26,42)]):
        base=(pivot[0]+j,pivot[1]+2*j)
        d.line([(1,21),base,(u-7,v-2)],fill=0,width=5)
        d.line([base,(u-6,v-2)],fill=1,width=2)
        dx,dy=u-base[0],v-base[1]
        length=(dx*dx+dy*dy)**.5
        def point(t,w):
            return (round(base[0]+t*dx-w*dy/length),round(base[1]+t*dy+w*dx/length))
        d.polygon([point(.43,-1.4),point(.88,-2.5),point(1,0),point(.96,1.8),point(.43,1)],fill=3)
        d.line([point(.52,-.7),point(.93,-1)],fill=4)
    d.polygon([(2,23),(7,11),(18,9),(21,15),(15,19),(8,18)],fill=1,outline=0)
    d.line([(5,19),(10,13),(17,12)],fill=2,width=2)
    return im


def paint(index,family):
    im=Image.new('L',(SIZE,SIZE),CLEAR)
    d=ImageDraw.Draw(im)
    spread=index%4
    sweep=index//4%4
    if family=='dragon': return membrane(index)
    if family=='crystal' and index in (3,15): return blades(index)
    if family=='bird' and index in (0,8,12): return crest(index)
    if family=='bird':
        # The distal primaries overlap like shingles. Gaps remain between their tips.
        for j in reversed(range(7)):
            feather(d,(2+j*2,19-j),(9+j*6,42-j*(4+sweep//2)-spread),3.5,1+j%2)
        for j in reversed(range(6)):
            feather(d,(1+2*j,17-j),(7+j*5,30-j*4),3,2)
        for j in reversed(range(5)):
            feather(d,(2+j,16-j),(8+j*4,20-j*3),2.5,2)
    elif family=='moth':
        for poly in [[(0,19),(10,12),(25,5),(45,1+spread),(43,12),(36,20),(24,25),(9,25)],
                     [(0,20),(13,20),(26,22),(37,29),(32,34),(23,36),(18,44-sweep),(14,36),(6,32)]]:
            d.polygon(poly,fill=2,outline=0)
        for end in [(42,4),(39,14),(28,21),(30,31),(17,39)]:
            d.line([(2,20),(14,20 if end[1]>20 else 13),end],fill=1)
        for x,y,r in [(30,12,4),(23,29,3)]:
            for rad,col in [(r+1,0),(r,3),(r-1,1),(1,4)]:
                d.ellipse((x-rad,y-rad,x+rad,y+rad),fill=col)
        for x,y in [(38,6),(36,8),(31,4),(29,6),(33,28),(20,34)]: d.point((x,y),fill=4)
    else:
        for j in reversed(range(7)):
            x,y=2+j*2,19-j
            u,v=9+j*6,41-j*6+sweep
            mid=((x+u)//2,(y+v)//2)
            length=max(1,((u-x)**2+(v-y)**2)**.5)
            nx,ny=round(-(v-y)*3.6/length),round((u-x)*3.6/length)
            edge=(mid[0]+nx,mid[1]+ny)
            d.polygon([(x,y),edge,(u,v),(mid[0]-nx,mid[1]-ny)],fill=2,outline=0)
            d.polygon([(x,y),edge,(u,v),mid],fill=1)
            d.line([(x,y),mid,(u,v)],fill=3)
            d.point(mid,fill=4)
    # Flight markings follow intact pigment islands and never bridge open feather gaps.
    pattern=index%5
    for y in range(SIZE):
        for x in range(SIZE):
            c=im.getpixel((x,y))
            if c not in (1,2): continue
            band=(x+2*y)//4
            if pattern==1 and band%6==0 and x>12: im.putpixel((x,y),c+1)
            if pattern==2 and (x-y)%13 in (0,1) and x>15: im.putpixel((x,y),3)
            if pattern==3 and (x+2*y)%17 in (0,1) and y>12: im.putpixel((x,y),3)
            if pattern==4 and (x+3*y)%19 in (0,1,2) and x>10: im.putpixel((x,y),c+1)
    # Tie the leading edge into the shoulder; keep the silhouette opaque at its hinge.
    d.line([(0,19),(5,16),(10,13)],fill=1,width=3)
    d.line([(0,18),(5,15),(10,12)],fill=3)
    return im


def rectangles(cells):
    """Merge adjacent coplanar pixels into quads without erasing painted detail."""
    cells=set(cells)
    while cells:
        x,y=min(cells,key=lambda p:(p[1],p[0]))
        w=1
        while (x+w,y) in cells: w+=1
        h=1
        while all((a,y+h) in cells for a in range(x,x+w)): h+=1
        cells.difference_update((a,b) for a in range(x,x+w) for b in range(y,y+h))
        yield x,y,x+w,y+h


def bake(index,family,key,colors,assets):
    if key=="v105":
        colors=[(20,16,26),(43,32,57),(65,44,84),(85,58,107),(109,83,131)]
    if index>=20:
        from wing_set import draw
        mask=draw(index-20)
    elif key=="v107":
        colors=[(56,40,37),(112,75,47),(169,119,66),(225,184,115),(255,229,166)]
        mask=crest(index)
    else:
        mask=paint(index,family)
    pixels={(x,y):c for y in range(SIZE) for x in range(SIZE) if (c:=mask.getpixel((x,y)))!=CLEAR}
    atlas=Image.new('RGBA',(64,64))
    # Shade the painted palette so the wing reads as a lit surface: light falls
    # from the shoulder toward the tips, outlines sink, upper edges catch light.
    for (x,y),c in pixels.items():
        light=1.10-.30*(y/SIZE)-.10*(x/SIZE)
        if (x,y-1) not in pixels: light+=.16
        elif (x,y+1) not in pixels or (x+1,y) not in pixels: light-=.14
        if c>=3 and (x+y)%7==0: light+=.08
        rgb=tuple(max(0,min(255,int(v*light+6))) for v in colors[c])
        atlas.putpixel((x,y),(*rgb,255))
    atlas.putpixel((63,63),(255,255,255,255))
    atlas.save(assets/'textures/wear'/f'{key}.png')
    m=Mesh()
    # The shell curves back from the shoulder, with extra relief along painted shafts.
    def depth(x,y):
        # Linear within each bake tile, including along merged-quad edges.
        def bend(value,center):
            start=value//6*6
            t=(value-start)/6
            return (1-t)*(start-center)**2+t*(start+6-center)**2
        return .07*x+.0028*bend(x,0)+.0018*bend(y,16)
    def thickness(c):
        return 1.45 if c in (0,3,4) else .85
    def point(x,y,z):
        return (x*.5,(y-18)*.5,depth(x,y)+z)
    def face(points,color):
        n=unit(cross(delta(points[1],points[0]),delta(points[2],points[0])))
        m.faces.append((color,n,points))
    for front in (False,True):
        groups={}
        for (x,y),c in pixels.items():
            h=thickness(c) if front else 0
            groups.setdefault((x//6,y//6,h),[]).append((x,y))
        for (_,_,h),group in groups.items():
            for x,y,u,v in rectangles(group):
                q=[point(x,y,h),point(u,y,h),point(u,v,h),point(x,v,h)]
                face(q if front else q[::-1],5)
    for (x,y),c in pixels.items():
        for dx,dy,a,b in [(-1,0,(x,y),(x,y+1)),(1,0,(x+1,y+1),(x+1,y)),
                          (0,-1,(x+1,y),(x,y)),(0,1,(x,y+1),(x+1,y+1))]:
            neighbor=pixels.get((x+dx,y+dy))
            lo=0 if neighbor is None else thickness(neighbor)
            hi=thickness(c)
            if lo<hi: face([point(*a,hi),point(*b,hi),point(*b,lo),point(*a,lo)],min(c,2))
    folder=assets/'models/solid'
    folder.mkdir(parents=True,exist_ok=True)
    palette=list(colors)+[(255,255,255)]
    m.save(folder/(key+'.bin'),palette)
    left=Mesh()
    for col,(x,y,z),quad in m.faces:
        left.faces.append((col,(-x,y,z),[(-a,b,c) for a,b,c in reversed(quad)]))
    left.save(folder/(key+'_left.bin'),palette)
    side=atlas.crop((0,0,SIZE,SIZE))
    pair=Image.new('RGBA',(SIZE*2,SIZE))
    pair.paste(ImageOps.mirror(side));pair.paste(side,(SIZE,0))
    return pair
