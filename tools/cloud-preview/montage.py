# montage.py out.png x y w h scale label=file ...
import sys
from PIL import Image, ImageDraw
out, x, y, w, h, s = sys.argv[1], *map(int, sys.argv[2:7])
items = [a.split('=', 1) for a in sys.argv[7:]]
cols = 2 if len(items) > 1 else 1
rows = (len(items) + cols - 1) // cols
sheet = Image.new('RGB', (cols * w * s, rows * (h * s + 18)), 'black')
d = ImageDraw.Draw(sheet)
for i, (label, f) in enumerate(items):
    im = Image.open(f).convert('RGB').crop((x, y, x + w, y + h)).resize((w * s, h * s), Image.NEAREST)
    ox, oy = (i % cols) * w * s, (i // cols) * (h * s + 18)
    sheet.paste(im, (ox, oy + 18)); d.text((ox + 4, oy + 3), label, fill='white')
sheet.save(out)
