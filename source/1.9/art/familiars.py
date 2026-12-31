"""Wardrobe entries for Minecraft's own textured animal rigs."""
from PIL import Image

# Stable slot order is shared with saved and multiplayer outfits.
ANIMALS = [
    ("Midnight Macaw", "parrot/parrot_blue", "254690"),
    ("Foxfire Kit", "fox/fox", "cc7339"),
    ("Jade Parakeet", "parrot/parrot_green", "539850"),
    ("Moonlit Rabbit", "rabbit/white", "dedbd1"),
    ("Calico Kitten", "cat/calico", "c79360"),
    ("Cloud Cockatiel", "parrot/parrot_grey", "aaa89b"),
    ("Ginger Tabby", "cat/red", "ce864c"),
    ("Snowshoe Siamese", "cat/siamese", "bbac94"),
    ("Velvet Rabbit", "rabbit/black", "50494b"),
    ("Midnight Kitten", "cat/all_black", "46434c"),
    ("Golden Macaw", "parrot/parrot_yellow_blue", "e9bb50"),
    ("Sand Rabbit", "rabbit/gold", "c5a469"),
    ("Scarlet Macaw", "parrot/parrot_red_blue", "cc4b44"),
    ("Briar Rabbit", "rabbit/brown", "926947"),
    ("Lantern Tabby", "cat/tabby", "988170"),
    ("Tuxedo Kitten", "cat/black", "54545e"),
    ("Snow Fox", "fox/snow_fox", "dce3e8"),
    ("Blue Shorthair", "cat/british_shorthair", "9293a2"),
    ("Pepper Rabbit", "rabbit/salt", "a09789"),
    ("Ragdoll Kitten", "cat/ragdoll", "d8c9bb"),
    ("Silver Wolf", "wolf/wolf", "c9c4c0"),
    ("Ashen Wolf", "wolf/wolf_ashen", "8d8f9c"),
    ("Midnight Wolf", "wolf/wolf_black", "3a3740"),
    ("Chestnut Wolf", "wolf/wolf_chestnut", "9a7866"),
    ("Rusty Wolf", "wolf/wolf_rusty", "b8693c"),
    ("Snowy Wolf", "wolf/wolf_snowy", "efece6"),
    ("Spotted Wolf", "wolf/wolf_spotted", "b98a4a"),
    ("Striped Wolf", "wolf/wolf_striped", "b59a72"),
    ("Woodland Wolf", "wolf/wolf_woods", "7a6350"),
    ("Silver Pup", "pup/wolf", "c9c4c0"),
    ("Ashen Pup", "pup/wolf_ashen", "8d8f9c"),
    ("Midnight Pup", "pup/wolf_black", "3a3740"),
    ("Chestnut Pup", "pup/wolf_chestnut", "9a7866"),
    ("Rusty Pup", "pup/wolf_rusty", "b8693c"),
    ("Snowy Pup", "pup/wolf_snowy", "efece6"),
    ("Spotted Pup", "pup/wolf_spotted", "b98a4a"),
    ("Striped Pup", "pup/wolf_striped", "b59a72"),
    ("Woodland Pup", "pup/wolf_woods", "7a6350"),
]
NAMES = "|".join(name for name, _, _ in ANIMALS)

# Hand-pixelled inventory portraits. Geometry and skins in-world come from Minecraft.
PORTRAITS = {
    "cat": ["##......##", "#p#....#p#", "#ss####ss#", "#ssssssss#", "#seess ees#".replace(" ",""), "#ssswpwss#", ".#swwwww#.", "..######.."],
    "fox": ["##......##", "#p#....#p#", "#ss####ss#", "#ssssssss#", ".#esssse#.", "..#wwww#..", "...#ee#...", "....##...."],
    "rabbit": [".##...##.", ".#p#.#p#.", ".#p#.#p#.", ".#s###s#.", "#sssssss#", "#essssse#", "#sswpwss#", ".#wwwww#.", "..#####.."],
    "wolf": ["#s......s#", "#ss####ss#", "#ssssssss#", "#sesssses#", "#sswwwwss#", ".#swppws#.", ".#swwwws#.", "..#s##s#.."],
    "pup": ["##......##", "#ss####ss#", "#ssssssss#", "#seessees#", "#seewwees#", "#sswppwss#", ".##wwww##."],
    "parrot": ["...##.....","..#ss##...","..#ssss#..",".#wwesss#.","#eeewsss#.","##e#ssss#.","...#ssss#.","....####.."],
}

def portrait(i):
    _, path, tint = ANIMALS[i]
    rgb = bytes.fromhex(tint)
    colors = {"s":tuple(rgb), "#":tuple(v//2 for v in rgb), "p":(205,142,143),
              "e":(29,27,31), "w":(235,228,212)}
    rows = PORTRAITS[path.split("/")[0]]
    im = Image.new("RGBA",(max(map(len,rows)),len(rows)))
    for y,row in enumerate(rows):
        for x,char in enumerate(row):
            if char in colors: im.putpixel((x,y), colors[char]+(255,))
    return im.resize((im.width*5,im.height*5),Image.Resampling.NEAREST)
