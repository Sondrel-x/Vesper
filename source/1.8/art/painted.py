"""Original cutout textures for the wearable layers. Pixel coordinates use a 128px tile."""
import math
from PIL import Image, ImageDraw, ImageOps
from atelier import colors, trail

def make(group,i,key,assets):
    c=colors(i)
    if group=='Trails':return None,trail(i,c),c
    from solid import bake
    return None,bake(group,i,key,assets),c
