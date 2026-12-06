"""Additional paired wing designs. Coordinates describe a single 48-pixel wing."""
from PIL import Image, ImageDraw
from wing_models import SIZE, CLEAR, feather

STYLES=[
    ("Wildwood", "30241f 604832 977047 b7974a f7cb78"),
    ("Twin Seraph", "555769 9393a6 c8c7ce e5e1d9 fff8e4"),
    ("Bloodveil Moth", "211621 4c2036 842a45 c34759 f09186"),
    ("Deathmask Moth", "302820 605143 927e66 b7aa88 e8dbb2"),
    ("Graveborn", "201b30 3b2852 67518b a785be e4cfe9"),
    ("Deep Echo", "101b22 163238 206066 3fada9 b2f4dc"),
    ("Cloud Angel", "626271 9394a2 c8c8ce e5e4e8 fffff4"),
    ("Astral Rook", "242037 403557 6a5689 a18bbe e7d8ff"),
    ("Gothic Spire", "19171e 292430 443a50 65566e 9b87a2"),
    ("Red Lightning", "371d30 732a43 bb3f54 ee5359 ffe2bc"),
    ("Honeywing", "593e32 926945 c99860 edca8d fff0c7"),
    ("Crimson Fiend", "2d1526 601b35 982643 d54159 ff7881"),
    ("Amethyst Imp", "23172f 4a2b59 754284 a25cae d996db"),
]

def sprig(d,start,end):
    d.line([start,end],fill=1,width=2)
    x,y=end
    d.polygon([(x-3,y+2),(x-1,y-2),(x+3,y-3),(x+2,y+1)],fill=3,outline=2)

def draw(i):
    im=Image.new('L',(SIZE,SIZE),CLEAR)
    d=ImageDraw.Draw(im)
    if i==0:
        d.line([(0,21),(11,19),(18,12),(27,10),(39,3)],fill=1,width=3)
        for x,y,u,v in [(10,20,18,30),(14,18,18,8),(20,12,25,22),(28,9,34,15),(32,7,32,2),(14,21,12,35)]:
            sprig(d,(x,y),(u,v))
        for x,y in [(25,30),(34,20),(16,40)]:d.polygon([(x,y-2),(x+1,y),(x,y+2),(x-2,y+1)],fill=4)
    elif i in (1,6,7):
        for j in range(7):
            if i==6: tip=(45-j*4,10+j*4); root=(1+j,17+j//2)
            elif i==1: tip=(37-j*3,2+j*3); root=(1+j,20)
            else: tip=(46-j*4,8+j*4); root=(3+j,15+j//3)
            feather(d,root,tip,4.8 if i==6 else 2.9,2 if j%3 else 3)
        if i==1:
            for j in range(5):feather(d,(2+j,26),(30-j*4,24+j*4),2.8,2)
        if i==7:
            d.line([(3,21),(9,11),(18,7),(26,8)],fill=1,width=4)
            for x,y in [(12,14),(27,24),(35,6),(22,34)]:
                d.line([(x-2,y),(x+2,y)],fill=3);d.line([(x,y-2),(x,y+2)],fill=4)
    elif i in (2,3,10):
        upper,lower={
          2: ([(1,19),(9,11),(23,7),(35,2),(39,10),(33,20),(18,24)],[(3,22),(19,17),(30,23),(26,32),(21,29),(16,44),(13,33),(8,36)]),
          3: ([(1,20),(10,12),(29,4),(44,5),(42,14),(34,20),(21,25)],[(3,23),(19,20),(33,22),(36,30),(28,36),(19,34),(10,29)]),
          10: ([(0,23),(13,15),(30,7),(40,0),(42,9),(36,17),(26,22),(14,25)],[(1,24),(14,20),(23,22),(30,27),(28,34),(19,38),(10,36),(5,30)])}[i]
        for poly in [upper,lower]:
            d.polygon(poly,fill=2,outline=0)
            for end in poly[2:5]:d.line([poly[0],end],fill=1)
        for x,y in ([(24,12),(17,26)] if i!=10 else [(28,12),(19,30)]):
            d.ellipse((x-4,y-3,x+4,y+3),fill=3,outline=1)
            if i==3:
                d.point((x-2,y),fill=0);d.point((x+1,y),fill=0);d.line([(x-1,y+3),(x+1,y+3)],fill=4)
            elif i==10:d.line([(x-2,y+1),(x+2,y-1)],fill=4)
            else:d.ellipse((x-2,y-1,x+2,y+1),fill=0)
    elif i in (4,5,8,11,12):
        # Each pair has its own arm, finger lengths and membrane contours.
        wrist,tip,fingers={
          4: ((16,4),(12,0),[(25,13),(23,31),(18,45),(12,36)]),
          5: ((19,6),(15,1),[(33,10),(43,22),(39,40),(29,32),(26,45)]),
          8: ((18,8),(21,0),[(29,12),(27,27),(23,43),(15,32),(12,40)]),
          11: ((18,5),(12,1),[(32,8),(43,21),(44,43),(33,31),(25,40)]),
          12: ((20,13),(15,6),[(32,11),(43,18),(45,28),(34,25),(27,32)])}[i]
        root=(1,22)
        inside={4:(7,30),5:(10,31),8:(8,27),11:(9,31),12:(8,28)}[i]
        fingers=fingers+[inside,root]
        for j,(a,b) in enumerate(zip(fingers,fingers[1:])):
            t=.46 if i in (4,8) else .24
            notch=tuple(round((1-t)*(a[k]+b[k])/2+t*wrist[k]) for k in range(2))
            d.polygon([wrist,a,notch,b],fill=2 if j%3!=1 else 1,outline=0)
        for j,end in enumerate(fingers):
            mid=((wrist[0]+end[0])//2+3,(wrist[1]+end[1])//2-1)
            d.line([wrist,mid,end],fill=0,width=3)
            d.line([mid,end],fill=3 if i!=8 else 2)
            if i==5:d.line([(end[0]-1,end[1]-3),end],fill=4,width=2)
        d.line([root,(9,16),wrist,tip],fill=1,width=3)
        d.line([(9,15),wrist,tip],fill=3)
        if i==4:
            for x,y in [(14,9),(17,16),(19,22)]:d.line([(x-2,y+1),(x+2,y-1)],fill=4)
    else:
        for pts in [[(1,21),(10,27),(9,18),(19,22),(17,12),(28,16),(26,6),(37,1)],
                    [(9,25),(17,30),(14,34),(23,32),(22,40),(30,36)],
                    [(24,14),(32,20),(32,14),(40,16),(38,8)]]:
            d.line(pts,fill=1,width=4);d.line(pts,fill=3,width=2)
            d.line(pts[-2:],fill=4,width=1)
    return im
