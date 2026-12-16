"""The one 2.1 art helper still used: the all-black kitten skin for the Midnight Kitten companion."""
from PIL import Image, ImageDraw


def midnight_kitten():
    # UV front of the 5x4 vanilla cat head begins at (5,5).
    skin=Image.new("RGB",(64,32),(32,30,40))
    pen=ImageDraw.Draw(skin)
    pen.rectangle((5,5,9,8),fill=(37,34,45))
    for x in (5,8):
        pen.line((x,6,x+1,6),fill=(66,196,96))
        pen.point((x,6),fill=(123,222,125))
    pen.rectangle((2,26,4,27),fill=(52,45,54))
    pen.point((3,26),fill=(173,105,123))
    for x in (2,8):
        pen.point((x,12),fill=(115,80,96))
    return skin

