# montage.py out.png x y w h scale label=file ...
# montage.py grid out.png cols "col|labels" "row|labels" "title" file ...   (files row by row; each cut to its top
#   KEEP rows, default all, e.g. to leave out the plain ground below a horizon; saved with a palette of 256 colours
#   so a large sheet stays small)
import os, sys
from PIL import Image, ImageDraw

if sys.argv[1] == 'grid':
    out, cols = sys.argv[2], int(sys.argv[3])
    col_labels, row_labels, title = sys.argv[4].split('|'), sys.argv[5].split('|'), sys.argv[6]
    tiles = [Image.open(f).convert('RGB') for f in sys.argv[7:]]
    keep = int(os.environ.get('KEEP', tiles[0].size[1]))
    tiles = [im.crop((0, 0, im.size[0], keep)) for im in tiles]
    w, h = tiles[0].size
    left, top, head = 110, 18, 20
    rows = (len(tiles) + cols - 1) // cols
    sheet = Image.new('RGB', (left + cols * w, head + top + rows * h), 'black')
    d = ImageDraw.Draw(sheet)
    d.text((4, 4), title, fill='white')
    for c, label in enumerate(col_labels):
        d.text((left + c * w + 4, head + 3), label, fill='white')
    for r, label in enumerate(row_labels):
        d.text((4, head + top + r * h + h // 2 - 6), label, fill='white')
    for i, im in enumerate(tiles):
        sheet.paste(im, (left + (i % cols) * w, head + top + (i // cols) * h))
    # Not dithered (that costs about a quarter more bytes): the low sun's glow bands a little.
    sheet.quantize(256, method=Image.Quantize.MEDIANCUT).save(out, optimize=True)
    sys.exit(0)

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
