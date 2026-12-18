"""Render the original Amt-X launcher artwork and platform container formats.
Requires Pillow; no network or generated-image dependency. Coordinates are in a1024px canvas.
"""
from pathlib import Path
from PIL import Image, ImageDraw, ImageFilter
ROOT = Path(__file__).resolve().parents[1]
SIZE = 1024
image = Image.new('RGB', (SIZE, SIZE))
pixels = image.load()
for y in range(SIZE):
    for x in range(SIZE):
        glow = max(0, 1 - (((x-430)/790)**2 + ((y-350)/790)**2))
        pixels[x, y] = (int(10+24*glow), int(12+15*glow), int(27+43*glow))
# A chip outline with symmetric contact pins, and an original intertwined AX mark.
layer = Image.new('RGBA', image.size)
draw = ImageDraw.Draw(layer)
outline = [(328,244),(696,244),(780,328),(780,696),(696,780),(328,780),(244,696),(244,328),(328,244)]
draw.line(outline, fill=(143,117,241,255), width=14, joint='curve')
for point in (352,432,592,672):
    for coords in ((point,208,point,244),(point,780,point,816),(208,point,244,point),(780,point,816,point)):
        draw.line(coords, fill=(142,177,232,255), width=12)
a = [(306,654),(432,354),(503,354),(607,598),(557,654),(466,431),(378,654)]
x1 = [(514,354),(586,354),(718,654),(645,654)]
x2 = [(641,354),(714,354),(579,654),(505,654)]
draw.polygon(a, fill=(192,166,255,255))
draw.polygon(x1, fill=(128,208,252,255))
draw.polygon(x2, fill=(163,187,255,255))
draw.polygon([(406,566),(513,566),(536,618),(384,618)], fill=(229,222,255,255))
# Subtle light behind the sharp, readable foreground.
image = Image.alpha_composite(image.convert('RGBA'), layer.filter(ImageFilter.GaussianBlur(20)).point(lambda v:int(v*.35)))
image = Image.alpha_composite(image, layer)
art = ROOT/'artwork'; art.mkdir(exist_ok=True)
image.save(art/'amtx-icon.png')
image.save(art/'amtx-icon.ico', sizes=[(16,16),(24,24),(32,32),(48,48),(64,64),(128,128),(256,256)])
image.resize((512,512), Image.Resampling.LANCZOS).save(ROOT/'composeApp/src/desktopMain/resources/amtx-icon.png')
for density, size in [('mdpi',48),('hdpi',72),('xhdpi',96),('xxhdpi',144),('xxxhdpi',192)]:
    dest=ROOT/f'composeApp/src/androidMain/res/mipmap-{density}'
    dest.mkdir(exist_ok=True)
    image.resize((size,size), Image.Resampling.LANCZOS).save(dest/'ic_launcher.png')
image.resize((432,432), Image.Resampling.LANCZOS).save(ROOT/'composeApp/src/androidMain/res/drawable/ic_launcher_foreground.png')
