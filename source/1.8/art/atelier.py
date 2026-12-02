"""Shared names, enamel palettes and trail glyphs."""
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
