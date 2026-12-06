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


def paint(index,family):
    im=Image.new('L',(SIZE,SIZE),CLEAR)
    d=ImageDraw.Draw(im)
    spread=index%4
    sweep=index//4%4
    if family=='bird':
        # The distal primaries overlap like shingles. Gaps remain between their tips.
        for j in reversed(range(7)):
            feather(d,(2+j*2,19-j),(9+j*6,42-j*(4+sweep//2)-spread),3.5,1+j%2)
        for j in reversed(range(6)):
            feather(d,(1+2*j,17-j),(7+j*5,30-j*4),3,2)
        for j in reversed(range(5)):
            feather(d,(2+j,16-j),(8+j*4,20-j*3),2.5,2)
    elif family=='dragon':
        wrist=(19,5+sweep)
        tips=[(46,2+spread),(43,16),(36,28+sweep),(25,36),(13,41-spread),(1,23)]
        for j,(a,b) in enumerate(zip(tips,tips[1:])):
            notch=((a[0]+b[0]+wrist[0])//3,(a[1]+b[1]+wrist[1])//3)
            d.polygon([wrist,a,notch,b],fill=1+j%2,outline=0)
            mid=((wrist[0]*2+a[0])//3,(wrist[1]*2+a[1])//3)
            d.line([wrist,mid,a],fill=3)
            d.point((mid[0]+1,mid[1]),fill=4)
        d.line([(0,19),(9,9),wrist,tips[0]],fill=3,width=2)
        d.line([(8,10),(16,4+sweep),wrist],fill=4)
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
    mask=paint(index,family)
    pixels={(x,y):c for y in range(SIZE) for x in range(SIZE) if (c:=mask.getpixel((x,y)))!=CLEAR}
    atlas=Image.new('RGBA',(64,64))
    for pos,c in pixels.items(): atlas.putpixel(pos,(*colors[c],255))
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
